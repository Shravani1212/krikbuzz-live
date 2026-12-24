package com.krikbuzz.live.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.dto.BallDto;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.entity.ExtraType;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MatchHubTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private AppProperties testProps(int replayCacheSize, int maxSessionBufferSize) {
        return testProps(replayCacheSize, 500, maxSessionBufferSize);
    }

    private AppProperties testProps(int replayCacheSize, int replayPageSize, int maxSessionBufferSize) {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/test", "u", "p", 5),
                new AppProperties.Security("12345678901234567890123456789012", 3600, "a@b.com", "pw"),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash"),
                new AppProperties.Simulator(false, 2000, 1500, 20,
                        new AppProperties.Simulator.DemoMatch("demo", "Demo", "A", "B")),
                new AppProperties.WebSocket(5000, 65536, replayCacheSize, replayPageSize, maxSessionBufferSize, 25000L)
        );
    }

    private Ball ballEntity(int seq) {
        return new Ball("demo", 1, seq, 1, seq / 6, seq % 6,
                "Kohli", "Starc", 1, 0, ExtraType.NONE, true, false, null, null, Instant.now());
    }

    private BallDto ballDto(int seq) {
        return BallDto.from(ballEntity(seq), null, 1_700_000_000_000L + seq);
    }

    private WebSocketSession mockSession(String id, List<String> sent) throws IOException {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        doAnswer(inv -> {
            WebSocketMessage<?> msg = inv.getArgument(0);
            if (msg instanceof TextMessage tm) {
                sent.add(tm.getPayload());
            }
            return null;
        }).when(session).sendMessage(any(WebSocketMessage.class));
        return session;
    }

    private List<String> summarize(List<String> payloads) throws Exception {
        List<String> out = new ArrayList<>();
        for (String p : payloads) {
            JsonNode node = objectMapper.readTree(p);
            String type = node.path("type").asText();
            if ("ball".equals(type)) {
                out.add("ball:" + node.path("seq").asInt());
            } else {
                out.add(type + ":" + node.path("text").asText());
            }
        }
        return out;
    }

    @Test
    void replayThenLiveOrdersDeduplicatesBallsAndPassesNonBallMessages() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        CountDownLatch replayStarted = new CountDownLatch(1);
        CountDownLatch releaseReplay = new CountDownLatch(1);

        MatchHub hub = new MatchHub(repo, objectMapper, testProps(500, 500)) {
            @Override
            boolean replayBalls(String matchId, int since, ClientSession client) {
                replayStarted.countDown();
                try {
                    assertTrue(releaseReplay.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                try {
                    return client.sendReplayBall(1, objectMapper.writeValueAsString(ballDto(1)))
                            && client.sendReplayBall(2, objectMapper.writeValueAsString(ballDto(2)))
                            && client.sendReplayBall(3, objectMapper.writeValueAsString(ballDto(3)));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }
        };

        List<String> sent = Collections.synchronizedList(new ArrayList<>());
        WebSocketSession session = mockSession("s1", sent);

        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            Future<?> registerFuture = exec.submit(() -> hub.register("demo", 0, session));
            assertTrue(replayStarted.await(5, TimeUnit.SECONDS));

            // Live traffic arrives while replay is still in progress (must buffer).
            hub.broadcastBall("demo", ballDto(2)); // overlap -> skipped after replay
            hub.broadcastBall("demo", ballDto(3)); // overlap -> skipped after replay
            hub.broadcast("demo", "{\"type\":\"chat\",\"text\":\"hello\"}"); // non-ball -> pass through
            hub.broadcastBall("demo", ballDto(4)); // new -> delivered after replay

            releaseReplay.countDown();
            registerFuture.get(5, TimeUnit.SECONDS);
        } finally {
            exec.shutdownNow();
        }

        // Now LIVE: send duplicate, out-of-order, non-ball, and next ball.
        hub.broadcastBall("demo", ballDto(4));
        hub.broadcastBall("demo", ballDto(2));
        hub.broadcast("demo", "{\"type\":\"leaderboard\",\"text\":\"updated\"}");
        hub.broadcastBall("demo", ballDto(5));

        assertEquals(
                List.of("ball:1", "ball:2", "ball:3", "chat:hello", "ball:4", "leaderboard:updated", "ball:5"),
                summarize(sent)
        );
    }

    @Test
    void broadcastsIdenticalJsonToAllClientsAndEvictsFailingSession() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), any(Pageable.class)))
                .thenReturn(List.of());
        MatchHub hub = new MatchHub(repo, objectMapper, testProps(500, 500));

        List<String> sentA = Collections.synchronizedList(new ArrayList<>());
        List<String> sentB = Collections.synchronizedList(new ArrayList<>());
        WebSocketSession sA = mockSession("a", sentA);
        WebSocketSession sB = mockSession("b", sentB);
        WebSocketSession bad = mock(WebSocketSession.class);
        when(bad.getId()).thenReturn("bad");
        when(bad.isOpen()).thenReturn(true);
        doThrow(new IOException("broken pipe")).when(bad).sendMessage(any(WebSocketMessage.class));

        hub.register("demo", 0, sA);
        hub.register("demo", 0, sB);
        hub.register("demo", 0, bad);
        assertEquals(3, hub.connectedCount("demo"));

        hub.broadcastBall("demo", ballDto(1));
        assertEquals(2, hub.connectedCount("demo"));
        assertEquals(1, sentA.size());
        assertEquals(1, sentB.size());
        assertSame(sentA.get(0), sentB.get(0), "Same serialized JSON string must be sent to every socket");
        verify(bad, atLeastOnce()).close(any(CloseStatus.class));
    }

    @Test
    void usesInMemoryCacheForRecentSinceAndFallsBackToSqlForOlder() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(1), any(Pageable.class)))
                .thenReturn(List.of(ballEntity(2), ballEntity(3), ballEntity(4), ballEntity(5)));

        MatchHub hub = new MatchHub(repo, objectMapper, testProps(3, 500));
        hub.broadcastBall("demo", ballDto(1));
        hub.broadcastBall("demo", ballDto(2));
        hub.broadcastBall("demo", ballDto(3));
        hub.broadcastBall("demo", ballDto(4));
        hub.broadcastBall("demo", ballDto(5));

        // Cache holds [3, 4, 5]. since=2 and since=3 are complete cache hits (no SQL).
        List<MatchHub.CachedBall> hitFrom2 = hub.loadReplayBalls("demo", 2);
        assertEquals(List.of(3, 4, 5), hitFrom2.stream().map(MatchHub.CachedBall::seq).toList());
        List<MatchHub.CachedBall> hitFrom5 = hub.loadReplayBalls("demo", 5);
        assertTrue(hitFrom5.isEmpty());
        verifyNoInteractions(repo);

        // since=1 is older than cache oldest-1 (2) -> falls back to paged SQL.
        List<MatchHub.CachedBall> fallback = hub.loadReplayBalls("demo", 1);
        assertEquals(List.of(2, 3, 4, 5), fallback.stream().map(MatchHub.CachedBall::seq).toList());
        verify(repo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(1), any(Pageable.class));
    }

    @Test
    void pagesDbReplayInBoundedKeysetChunks() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), argThat(p -> p.getPageSize() == 2)))
                .thenReturn(List.of(ballEntity(1), ballEntity(2)));
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(2), argThat(p -> p.getPageSize() == 2)))
                .thenReturn(List.of(ballEntity(3), ballEntity(4)));
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(4), argThat(p -> p.getPageSize() == 2)))
                .thenReturn(List.of(ballEntity(5)));

        MatchHub hub = new MatchHub(repo, objectMapper, testProps(500, 2, 500));
        List<String> sent = Collections.synchronizedList(new ArrayList<>());
        WebSocketSession session = mockSession("paged", sent);

        hub.register("demo", 0, session);

        assertEquals(List.of("ball:1", "ball:2", "ball:3", "ball:4", "ball:5"), summarize(sent));
        verify(repo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), argThat(p -> p.getPageSize() == 2));
        verify(repo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(2), argThat(p -> p.getPageSize() == 2));
        verify(repo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(4), argThat(p -> p.getPageSize() == 2));
        verifyNoMoreInteractions(repo);
    }

    @Test
    void evictsReplayingSessionWhenBoundedBufferOverflows() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        CountDownLatch replayStarted = new CountDownLatch(1);
        CountDownLatch releaseReplay = new CountDownLatch(1);

        MatchHub hub = new MatchHub(repo, objectMapper, testProps(500, 2)) {
            @Override
            boolean replayBalls(String matchId, int since, ClientSession client) {
                replayStarted.countDown();
                try {
                    assertTrue(releaseReplay.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                return true;
            }
        };

        List<String> sent = Collections.synchronizedList(new ArrayList<>());
        WebSocketSession slow = mockSession("slow", sent);
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            Future<?> reg = exec.submit(() -> hub.register("demo", 0, slow));
            assertTrue(replayStarted.await(5, TimeUnit.SECONDS));

            hub.broadcastBall("demo", ballDto(1));
            hub.broadcastBall("demo", ballDto(2));
            hub.broadcastBall("demo", ballDto(3)); // exceeds maxBufferSize=2

            releaseReplay.countDown();
            reg.get(5, TimeUnit.SECONDS);
        } finally {
            exec.shutdownNow();
        }

        assertEquals(0, hub.connectedCount("demo"));
        verify(slow).close(argThat(status -> status.getCode() == CloseStatus.SESSION_NOT_RELIABLE.getCode()));
    }

    @Test
    void slowSessionDoesNotBlockHealthyClientWithVirtualThreads() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), any(Pageable.class)))
                .thenReturn(List.of());

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            MatchHub hub = new MatchHub(repo, objectMapper, testProps(500, 500), executor);

            CountDownLatch healthyReceived = new CountDownLatch(1);
            CountDownLatch releaseSlow = new CountDownLatch(1);

            WebSocketSession slow = mock(WebSocketSession.class);
            when(slow.getId()).thenReturn("slow");
            when(slow.isOpen()).thenReturn(true);
            doAnswer(inv -> {
                releaseSlow.await(5, TimeUnit.SECONDS);
                return null;
            }).when(slow).sendMessage(any(WebSocketMessage.class));

            List<String> healthySent = Collections.synchronizedList(new ArrayList<>());
            WebSocketSession healthy = mock(WebSocketSession.class);
            when(healthy.getId()).thenReturn("healthy");
            when(healthy.isOpen()).thenReturn(true);
            doAnswer(inv -> {
                WebSocketMessage<?> msg = inv.getArgument(0);
                if (msg instanceof TextMessage tm) {
                    healthySent.add(tm.getPayload());
                    healthyReceived.countDown();
                }
                return null;
            }).when(healthy).sendMessage(any(WebSocketMessage.class));

            hub.register("demo", 0, slow);
            hub.register("demo", 0, healthy);

            long startMs = System.currentTimeMillis();
            MatchHub.BroadcastMetrics metrics = hub.broadcastBall("demo", ballDto(1));
            long handoffMs = System.currentTimeMillis() - startMs;

            assertEquals(2, metrics.clients());
            assertTrue(handoffMs < 200, "Broadcast handoff should not block on slow session, took " + handoffMs + "ms");
            assertTrue(healthyReceived.await(500, TimeUnit.MILLISECONDS),
                    "Healthy client must receive ball while slow session is still blocked");
            assertEquals(1, healthySent.size());

            releaseSlow.countDown();
        }
    }
}
