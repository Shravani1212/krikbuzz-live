package com.krikbuzz.live.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.match.Ball;
import com.krikbuzz.live.match.BallDto;
import com.krikbuzz.live.match.BallRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.SessionLimitExceededException;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

@Component
public class MatchHub {

    private static final Logger log = LoggerFactory.getLogger(MatchHub.class);

    private final BallRepository ballRepository;
    private final ObjectMapper objectMapper;
    private final int replayCacheSize;
    private final int maxSessionBufferSize;
    private final int sendTimeLimitMs;
    private final int sendBufferSizeBytes;

    private final ConcurrentHashMap<String, Set<ClientSession>> rooms = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ClientSession> sessionsById = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> matchBySessionId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReplayCache> replayCaches = new ConcurrentHashMap<>();

    public MatchHub(BallRepository ballRepository,
                    ObjectMapper objectMapper,
                    AppProperties props) {
        this.ballRepository = ballRepository;
        this.objectMapper = objectMapper;
        AppProperties.WebSocket ws = props.websocket();
        this.replayCacheSize = ws.replayCacheSize();
        this.maxSessionBufferSize = ws.maxSessionBufferSize();
        this.sendTimeLimitMs = ws.sendTimeLimitMs();
        this.sendBufferSizeBytes = ws.sendBufferSizeBytes();
    }

    public void register(String matchId, int since, WebSocketSession rawSession) {
        WebSocketSession wrapped = wrapSession(rawSession);
        ClientSession client = new ClientSession(wrapped, since, maxSessionBufferSize);

        // (1) Register as REPLAYING so live broadcasts buffer instead of overtaking replay.
        matchBySessionId.put(wrapped.getId(), matchId);
        sessionsById.put(wrapped.getId(), client);
        rooms.computeIfAbsent(matchId, k -> new CopyOnWriteArraySet<>()).add(client);

        try {
            // (2) Replay balls with seq > since in order (in-memory cache first, SQL fallback).
            List<CachedBall> replay = loadReplayBalls(matchId, since);
            for (CachedBall ball : replay) {
                if (!client.sendReplayBall(ball.seq(), ball.json())) {
                    unregister(wrapped.getId());
                    return;
                }
            }

            // (3) Flush buffered messages (balls skip seq <= lastSentSeq; non-balls pass through)
            // (4) Atomically switch to LIVE while holding the per-session lock.
            if (!client.flushAndGoLive()) {
                unregister(wrapped.getId());
            }
        } catch (Exception ex) {
            log.warn("Failed during replay for session {} on match {}: {}",
                    wrapped.getId(), matchId, ex.getMessage());
            client.closeQuietly(CloseStatus.SERVER_ERROR.withReason("Replay failed"));
            unregister(wrapped.getId());
        }
    }

    public void unregister(String sessionId) {
        String matchId = matchBySessionId.remove(sessionId);
        ClientSession client = sessionsById.remove(sessionId);
        if (matchId != null && client != null) {
            Set<ClientSession> room = rooms.get(matchId);
            if (room != null) {
                room.remove(client);
                if (room.isEmpty()) {
                    rooms.remove(matchId, room);
                }
            }
        }
    }

    /**
     * Serializes a ball once, stores it in the replay cache, and fans out the same JSON string to all clients.
     * Never throws so it cannot disrupt the simulator loop.
     */
    public void broadcastBall(String matchId, BallDto ball) {
        try {
            String json = objectMapper.writeValueAsString(ball);
            cacheBall(matchId, ball.seq(), json);
            deliverToRoom(matchId, new QueuedMessage(true, ball.seq(), json));
        } catch (Exception ex) {
            log.error("Failed to broadcast ball seq={} for match {}: {}", ball.seq(), matchId, ex.getMessage());
        }
    }

    /**
     * Broadcasts an already-serialized JSON message (ball or non-ball) to all clients of a match.
     * Never throws so it cannot disrupt callers.
     */
    public void broadcast(String matchId, String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            String type = node.path("type").asText("");
            QueuedMessage message;
            if ("ball".equals(type) && node.path("seq").canConvertToInt()) {
                int seq = node.path("seq").asInt();
                cacheBall(matchId, seq, json);
                message = new QueuedMessage(true, seq, json);
            } else {
                message = new QueuedMessage(false, -1, json);
            }
            deliverToRoom(matchId, message);
        } catch (Exception ex) {
            log.error("Failed to broadcast message for match {}: {}", matchId, ex.getMessage());
        }
    }

    @Scheduled(
            fixedDelayString = "${app.websocket.ping-interval-ms:25000}",
            initialDelayString = "${app.websocket.ping-interval-ms:25000}"
    )
    public void pingAll() {
        PingMessage ping = new PingMessage();
        for (Map.Entry<String, ClientSession> entry : sessionsById.entrySet()) {
            ClientSession client = entry.getValue();
            if (!client.sendPing(ping)) {
                unregister(entry.getKey());
            }
        }
    }

    public int connectedCount(String matchId) {
        Set<ClientSession> room = rooms.get(matchId);
        return room == null ? 0 : room.size();
    }

    private void deliverToRoom(String matchId, QueuedMessage message) {
        Set<ClientSession> room = rooms.get(matchId);
        if (room == null || room.isEmpty()) {
            return;
        }
        for (ClientSession client : room) {
            if (!client.deliver(message)) {
                unregister(client.id());
            }
        }
    }

    private void cacheBall(String matchId, int seq, String json) {
        replayCaches.computeIfAbsent(matchId, k -> new ReplayCache(replayCacheSize))
                .record(seq, json);
    }

    List<CachedBall> loadReplayBalls(String matchId, int since) {
        ReplayCache cache = replayCaches.get(matchId);
        if (cache != null) {
            Optional<List<CachedBall>> cached = cache.getIfComplete(since);
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        long serverTs = System.currentTimeMillis();
        List<Ball> rows = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, since);
        List<CachedBall> result = new ArrayList<>(rows.size());
        for (Ball row : rows) {
            try {
                String json = objectMapper.writeValueAsString(BallDto.from(row, null, serverTs));
                result.add(new CachedBall(row.getSeq(), json));
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to serialize replayed ball seq=" + row.getSeq(), ex);
            }
        }
        return result;
    }

    protected WebSocketSession wrapSession(WebSocketSession rawSession) {
        if (rawSession instanceof ConcurrentWebSocketSessionDecorator) {
            return rawSession;
        }
        return new ConcurrentWebSocketSessionDecorator(
                rawSession,
                sendTimeLimitMs,
                sendBufferSizeBytes,
                ConcurrentWebSocketSessionDecorator.OverflowStrategy.TERMINATE
        );
    }

    enum State {
        REPLAYING,
        LIVE
    }

    record CachedBall(int seq, String json) {}

    record QueuedMessage(boolean isBall, int seq, String json) {}

    static final class ReplayCache {
        private final int maxSize;
        private final ArrayDeque<CachedBall> balls = new ArrayDeque<>();

        ReplayCache(int maxSize) {
            this.maxSize = maxSize;
        }

        synchronized void record(int seq, String json) {
            if (balls.isEmpty()) {
                balls.addLast(new CachedBall(seq, json));
                return;
            }
            int lastSeq = balls.peekLast().seq();
            if (seq <= lastSeq) {
                return;
            }
            if (seq > lastSeq + 1) {
                // Gap detected: reset so cache never serves an incomplete range.
                balls.clear();
            }
            balls.addLast(new CachedBall(seq, json));
            while (balls.size() > maxSize) {
                balls.removeFirst();
            }
        }

        synchronized Optional<List<CachedBall>> getIfComplete(int since) {
            if (balls.isEmpty()) {
                return Optional.empty();
            }
            int oldest = balls.peekFirst().seq();
            int newest = balls.peekLast().seq();
            if (since >= newest) {
                return Optional.of(List.of());
            }
            if (since < oldest - 1) {
                return Optional.empty();
            }
            List<CachedBall> slice = new ArrayList<>();
            for (CachedBall ball : balls) {
                if (ball.seq() > since) {
                    slice.add(ball);
                }
            }
            return Optional.of(slice);
        }
    }

    static final class ClientSession {
        private final WebSocketSession session;
        private final Object lock = new Object();
        private final ArrayDeque<QueuedMessage> buffer = new ArrayDeque<>();
        private final int maxBufferSize;

        private State state = State.REPLAYING;
        private int lastSentSeq;
        private boolean closed = false;

        ClientSession(WebSocketSession session, int since, int maxBufferSize) {
            this.session = session;
            this.lastSentSeq = since;
            this.maxBufferSize = maxBufferSize;
        }

        String id() {
            return session.getId();
        }

        boolean sendReplayBall(int seq, String json) {
            synchronized (lock) {
                if (closed || !session.isOpen()) {
                    closed = true;
                    return false;
                }
                if (seq <= lastSentSeq) {
                    return true;
                }
                if (!sendTextLocked(json)) {
                    return false;
                }
                lastSentSeq = seq;
                return true;
            }
        }

        boolean flushAndGoLive() {
            synchronized (lock) {
                if (closed || !session.isOpen()) {
                    closed = true;
                    return false;
                }
                while (!buffer.isEmpty()) {
                    QueuedMessage msg = buffer.pollFirst();
                    if (msg.isBall()) {
                        if (msg.seq() <= lastSentSeq) {
                            continue;
                        }
                        if (!sendTextLocked(msg.json())) {
                            return false;
                        }
                        lastSentSeq = msg.seq();
                    } else {
                        if (!sendTextLocked(msg.json())) {
                            return false;
                        }
                    }
                }
                state = State.LIVE;
                return true;
            }
        }

        boolean deliver(QueuedMessage msg) {
            boolean overflow = false;
            synchronized (lock) {
                if (closed || !session.isOpen()) {
                    closed = true;
                    return false;
                }
                if (state == State.REPLAYING) {
                    if (buffer.size() >= maxBufferSize) {
                        closed = true;
                        overflow = true;
                    } else {
                        buffer.addLast(msg);
                        return true;
                    }
                } else {
                    if (msg.isBall()) {
                        if (msg.seq() <= lastSentSeq) {
                            return true;
                        }
                        if (!sendTextLocked(msg.json())) {
                            return false;
                        }
                        lastSentSeq = msg.seq();
                        return true;
                    }
                    return sendTextLocked(msg.json());
                }
            }
            if (overflow) {
                closeQuietly(CloseStatus.SESSION_NOT_RELIABLE.withReason("Replay buffer overflow"));
            }
            return false;
        }

        boolean sendPing(PingMessage ping) {
            synchronized (lock) {
                if (closed || !session.isOpen()) {
                    closed = true;
                    return false;
                }
                try {
                    session.sendMessage(ping);
                    return true;
                } catch (IOException | SessionLimitExceededException | IllegalStateException ex) {
                    closed = true;
                    closeQuietly(CloseStatus.SESSION_NOT_RELIABLE.withReason("Ping failed"));
                    return false;
                }
            }
        }

        private boolean sendTextLocked(String json) {
            try {
                session.sendMessage(new TextMessage(json));
                return true;
            } catch (IOException | SessionLimitExceededException | IllegalStateException ex) {
                closed = true;
                closeQuietly(CloseStatus.SESSION_NOT_RELIABLE.withReason("Send failed"));
                return false;
            }
        }

        void closeQuietly(CloseStatus status) {
            try {
                if (session.isOpen()) {
                    session.close(status);
                }
            } catch (Exception ignored) {
                // Best effort cleanup
            }
        }
    }
}
