package com.krikbuzz.live.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.config.ReplayConnectionGuard;
import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.dto.BallDto;
import com.krikbuzz.live.match.repository.BallRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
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
import java.util.concurrent.Executor;

@Component
public class MatchHub {

    private static final Logger log = LoggerFactory.getLogger(MatchHub.class);

    private final BallRepository ballRepository;
    private final ObjectMapper objectMapper;
    private final Executor sendExecutor;
    private final ObjectProvider<MatchEventBus> eventBusProvider;
    private final MatchEventBus directEventBus;
    private final ReplayConnectionGuard replayGuard;
    private final int replayCacheSize;
    private final int replayPageSize;
    private final int maxSessionBufferSize;
    private final int sendTimeLimitMs;
    private final int sendBufferSizeBytes;

    private final ConcurrentHashMap<String, Set<ClientSession>> rooms = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ClientSession> sessionsById = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> matchBySessionId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReplayCache> replayCaches = new ConcurrentHashMap<>();

    @Autowired
    public MatchHub(BallRepository ballRepository,
                    ObjectMapper objectMapper,
                    AppProperties props,
                    @Qualifier("wsSendExecutor") Executor sendExecutor,
                    ObjectProvider<MatchEventBus> eventBusProvider,
                    ReplayConnectionGuard replayGuard) {
        this.ballRepository = ballRepository;
        this.objectMapper = objectMapper;
        this.sendExecutor = sendExecutor;
        this.eventBusProvider = eventBusProvider;
        this.directEventBus = null;
        this.replayGuard = replayGuard;
        AppProperties.WebSocket ws = props.websocket();
        this.replayCacheSize = ws.replayCacheSize();
        this.replayPageSize = ws.replayPageSize();
        this.maxSessionBufferSize = ws.maxSessionBufferSize();
        this.sendTimeLimitMs = ws.sendTimeLimitMs();
        this.sendBufferSizeBytes = ws.sendBufferSizeBytes();
    }

    /**
     * Convenience constructor for synchronous unit tests (optional event bus).
     */
    public MatchHub(BallRepository ballRepository,
                    ObjectMapper objectMapper,
                    AppProperties props,
                    Executor sendExecutor,
                    MatchEventBus directEventBus) {
        this.ballRepository = ballRepository;
        this.objectMapper = objectMapper;
        this.sendExecutor = sendExecutor;
        this.eventBusProvider = null;
        this.directEventBus = directEventBus;
        this.replayGuard = null;
        AppProperties.WebSocket ws = props.websocket();
        this.replayCacheSize = ws.replayCacheSize();
        this.replayPageSize = ws.replayPageSize();
        this.maxSessionBufferSize = ws.maxSessionBufferSize();
        this.sendTimeLimitMs = ws.sendTimeLimitMs();
        this.sendBufferSizeBytes = ws.sendBufferSizeBytes();
    }

    public MatchHub(BallRepository ballRepository,
                    ObjectMapper objectMapper,
                    AppProperties props,
                    Executor sendExecutor) {
        this(ballRepository, objectMapper, props, sendExecutor, (MatchEventBus) null);
    }

    /**
     * Convenience constructor for synchronous unit tests.
     */
    public MatchHub(BallRepository ballRepository,
                    ObjectMapper objectMapper,
                    AppProperties props) {
        this(ballRepository, objectMapper, props, Runnable::run, (MatchEventBus) null);
    }

    public void register(String matchId, int since, WebSocketSession rawSession) {
        WebSocketSession wrapped = wrapSession(rawSession);
        ClientSession client = new ClientSession(wrapped, since, maxSessionBufferSize);

        // (1) Register as REPLAYING so live broadcasts buffer instead of overtaking replay.
        matchBySessionId.put(wrapped.getId(), matchId);
        sessionsById.put(wrapped.getId(), client);
        rooms.computeIfAbsent(matchId, k -> new CopyOnWriteArraySet<>()).add(client);

        try {
            // (2) Replay balls with seq > since in order (in-memory 500-ball cache first, paged SQL fallback).
            if (!replayBalls(matchId, since, client)) {
                unregister(wrapped.getId());
                return;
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
     * Serializes a ball once, stores it in the replay cache, and enqueues the same JSON string
     * for async per-session delivery. Never throws so it cannot disrupt the simulator loop.
     */
    public BroadcastMetrics broadcastBall(String matchId, BallDto ball) {
        long startNanos = System.nanoTime();
        try {
            String json = objectMapper.writeValueAsString(ball);
            cacheBall(matchId, ball.seq(), json);
            int clients = deliverToRoom(matchId, new QueuedMessage(true, ball.seq(), json));
            publishToBus(matchId, json);
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return new BroadcastMetrics(clients, elapsedMs);
        } catch (Exception ex) {
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            log.error("Failed to broadcast ball seq={} for match {}: {}", ball.seq(), matchId, ex.getMessage());
            return new BroadcastMetrics(0, elapsedMs);
        }
    }

    /**
     * Broadcasts an already-serialized JSON message (ball or non-ball) to local clients
     * and publishes it to peer WebSocket instances when Redis Pub/Sub is enabled.
     * Never throws so it cannot disrupt callers.
     */
    public void broadcast(String matchId, String json) {
        deliverLocal(matchId, json);
        publishToBus(matchId, json);
    }

    /**
     * Delivers an already-serialized JSON message ONLY to sessions connected to this node
     * (never re-published to Redis), updating ReplayCache for "ball" messages.
     */
    public void deliverLocal(String matchId, String json) {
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
            log.error("Failed to deliver message for match {}: {}", matchId, ex.getMessage());
        }
    }

    private void publishToBus(String matchId, String json) {
        try {
            MatchEventBus bus = directEventBus != null
                    ? directEventBus
                    : (eventBusProvider != null ? eventBusProvider.getIfAvailable() : null);
            if (bus != null) {
                bus.publish(matchId, json);
            }
        } catch (Exception ex) {
            log.warn("Event bus publish failed for match={} (local clients unaffected): {}", matchId, ex.getMessage());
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

    private int deliverToRoom(String matchId, QueuedMessage message) {
        Set<ClientSession> room = rooms.get(matchId);
        if (room == null || room.isEmpty()) {
            return 0;
        }
        int handedOff = 0;
        for (ClientSession client : room) {
            String sessionId = client.id();
            boolean accepted = client.deliver(message, sendExecutor, () -> unregister(sessionId));
            if (accepted) {
                handedOff++;
            } else {
                unregister(sessionId);
            }
        }
        return handedOff;
    }

    private void cacheBall(String matchId, int seq, String json) {
        replayCaches.computeIfAbsent(matchId, k -> new ReplayCache(replayCacheSize))
                .record(seq, json);
    }

    /**
     * Attaches generated commentary to the cached ball JSON so subsequent WebSocket replays include it.
     */
    public void attachCommentary(String matchId, int seq, String commentary) {
        ReplayCache cache = replayCaches.get(matchId);
        if (cache == null || commentary == null) {
            return;
        }
        cache.updateCommentary(seq, commentary, objectMapper);
    }

    boolean replayBalls(String matchId, int since, ClientSession client) {
        ReplayCache cache = replayCaches.get(matchId);
        if (cache != null) {
            Optional<List<CachedBall>> cached = cache.getIfComplete(since);
            if (cached.isPresent()) {
                for (CachedBall ball : cached.get()) {
                    if (!client.sendReplayBall(ball.seq(), ball.json())) {
                        return false;
                    }
                }
                return true;
            }
        }
        // Cache miss: reserve a bounded replay DB permit so cold replays cannot starve other endpoints.
        boolean acquired = false;
        if (replayGuard != null) {
            acquired = replayGuard.tryAcquire("ws-replay:" + matchId);
            if (!acquired) {
                throw new IllegalStateException("Replay DB capacity busy; retry shortly");
            }
        }
        try {
            int cursor = Math.max(since, 0);
            long serverTs = System.currentTimeMillis();
            int pageSize = Math.max(1, replayPageSize);
            while (true) {
                List<Ball> page = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                        matchId, cursor, PageRequest.of(0, pageSize));
                if (page.isEmpty()) {
                    return true;
                }
                for (Ball row : page) {
                    try {
                        String json = objectMapper.writeValueAsString(BallDto.from(row, null, serverTs));
                        if (!client.sendReplayBall(row.getSeq(), json)) {
                            return false;
                        }
                    } catch (Exception ex) {
                        throw new IllegalStateException("Failed to serialize replayed ball seq=" + row.getSeq(), ex);
                    }
                }
                cursor = page.get(page.size() - 1).getSeq();
                if (page.size() < pageSize) {
                    return true;
                }
            }
        } finally {
            if (acquired) {
                replayGuard.release();
            }
        }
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
        int cursor = Math.max(since, 0);
        int pageSize = Math.max(1, replayPageSize);
        List<CachedBall> result = new ArrayList<>();
        while (true) {
            List<Ball> page = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                    matchId, cursor, PageRequest.of(0, pageSize));
            if (page.isEmpty()) {
                break;
            }
            for (Ball row : page) {
                try {
                    String json = objectMapper.writeValueAsString(BallDto.from(row, null, serverTs));
                    result.add(new CachedBall(row.getSeq(), json));
                } catch (Exception ex) {
                    throw new IllegalStateException("Failed to serialize replayed ball seq=" + row.getSeq(), ex);
                }
            }
            cursor = page.get(page.size() - 1).getSeq();
            if (page.size() < pageSize) {
                break;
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

    public record BroadcastMetrics(int clients, long broadcastMs) {}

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

        synchronized void updateCommentary(int seq, String commentary, ObjectMapper objectMapper) {
            if (balls.isEmpty()) {
                return;
            }
            int size = balls.size();
            for (int i = 0; i < size; i++) {
                CachedBall current = balls.pollFirst();
                if (current != null && current.seq() == seq) {
                    try {
                        JsonNode node = objectMapper.readTree(current.json());
                        if (node instanceof com.fasterxml.jackson.databind.node.ObjectNode obj) {
                            obj.put("commentary", commentary);
                            current = new CachedBall(seq, objectMapper.writeValueAsString(obj));
                        }
                    } catch (Exception ignored) {
                        // Keep original cached JSON if update fails
                    }
                }
                balls.addLast(current);
            }
        }
    }

    static final class ClientSession {
        private final WebSocketSession session;
        private final Object lock = new Object();
        private final ArrayDeque<QueuedMessage> buffer = new ArrayDeque<>();
        private final ArrayDeque<QueuedMessage> outbound = new ArrayDeque<>();
        private final int maxBufferSize;

        private State state = State.REPLAYING;
        private int lastSentSeq;
        private int lastEnqueuedSeq;
        private boolean draining = false;
        private boolean closed = false;

        ClientSession(WebSocketSession session, int since, int maxBufferSize) {
            this.session = session;
            this.lastSentSeq = since;
            this.lastEnqueuedSeq = since;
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
                lastEnqueuedSeq = seq;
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
                        lastEnqueuedSeq = msg.seq();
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

        boolean deliver(QueuedMessage msg, Executor sendExecutor, Runnable onEvict) {
            boolean overflow = false;
            boolean startDrain = false;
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
                        if (msg.seq() <= lastEnqueuedSeq) {
                            return true;
                        }
                        lastEnqueuedSeq = msg.seq();
                    }
                    if (outbound.size() >= maxBufferSize) {
                        closed = true;
                        outbound.clear();
                        overflow = true;
                    } else {
                        outbound.addLast(msg);
                        if (!draining) {
                            draining = true;
                            startDrain = true;
                        }
                    }
                }
            }
            if (overflow) {
                closeQuietly(CloseStatus.SESSION_NOT_RELIABLE.withReason("Session buffer overflow"));
                return false;
            }
            if (startDrain) {
                try {
                    sendExecutor.execute(() -> drainOutbound(onEvict));
                } catch (Exception ex) {
                    synchronized (lock) {
                        closed = true;
                        draining = false;
                        outbound.clear();
                    }
                    closeQuietly(CloseStatus.SERVER_ERROR.withReason("Send executor unavailable"));
                    return false;
                }
            }
            return true;
        }

        private void drainOutbound(Runnable onEvict) {
            boolean shouldEvict = false;
            while (true) {
                QueuedMessage next;
                synchronized (lock) {
                    if (closed || !session.isOpen()) {
                        closed = true;
                        draining = false;
                        outbound.clear();
                        shouldEvict = true;
                        break;
                    }
                    next = outbound.pollFirst();
                    if (next == null) {
                        draining = false;
                        break;
                    }
                }
                if (!sendTextOutsideLock(next.json())) {
                    synchronized (lock) {
                        closed = true;
                        draining = false;
                        outbound.clear();
                    }
                    shouldEvict = true;
                    break;
                }
                if (next.isBall()) {
                    synchronized (lock) {
                        if (next.seq() > lastSentSeq) {
                            lastSentSeq = next.seq();
                        }
                    }
                }
            }
            if (shouldEvict) {
                onEvict.run();
            }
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

        private boolean sendTextOutsideLock(String json) {
            try {
                session.sendMessage(new TextMessage(json));
                return true;
            } catch (IOException | SessionLimitExceededException | IllegalStateException ex) {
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
