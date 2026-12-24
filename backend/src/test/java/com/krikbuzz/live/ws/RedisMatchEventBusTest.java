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
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RedisMatchEventBusTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private AppProperties testProps() {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/test", "u", "p", 5),
                new AppProperties.Security("12345678901234567890123456789012", 3600, "a@b.com", "pw"),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash"),
                new AppProperties.Simulator(false, 2000, 1500, 20,
                        new AppProperties.Simulator.DemoMatch("demo", "Demo", "A", "B")),
                new AppProperties.WebSocket(5000, 65536, 500, 500, 500, 25000L),
                new AppProperties.Commentary(4, 10000L, 64, 2),
                new AppProperties.Retention(0, 1000),
                new AppProperties.Redis(true, "redis://localhost:6379", "krikbuzz:match:")
        );
    }

    private WebSocketSession mockSession(String id, List<String> sent) throws Exception {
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

    private BallDto ballDto(int seq) {
        Ball entity = new Ball("demo", 1, seq, 1, 0, seq,
                "Aarav Mehta", "Dylan Cole", 4, 0, ExtraType.NONE, true, false, null, null, Instant.now());
        return BallDto.from(entity, null, 1_700_000_000_000L + seq);
    }

    @Test
    void twoNodesFanOutBallsAndChatWithoutEchoOrDuplicates() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), any(Pageable.class)))
                .thenReturn(List.of());

        StringRedisTemplate templateA = mock(StringRedisTemplate.class);
        StringRedisTemplate templateB = mock(StringRedisTemplate.class);

        AtomicInteger publishCount = new AtomicInteger();
        List<RedisMatchEventBus> subscribers = new ArrayList<>();

        MatchHub[] hubs = new MatchHub[2];
        RedisMatchEventBus[] buses = new RedisMatchEventBus[2];

        buses[0] = new RedisMatchEventBus(templateA, objectMapper, null, "krikbuzz:match:", "node-a") {
            @Override
            public void publish(String matchId, String json) {
                publishCount.incrementAndGet();
                try {
                    String env = objectMapper.writeValueAsString(new EventEnvelope("node-a", matchId, json));
                    DefaultMessage msg = new DefaultMessage(
                            ("krikbuzz:match:" + matchId).getBytes(StandardCharsets.UTF_8),
                            env.getBytes(StandardCharsets.UTF_8)
                    );
                    for (RedisMatchEventBus sub : subscribers) sub.onMessage(msg, null);
                } catch (Exception e) {
                    fail(e);
                }
            }
        };
        hubs[0] = new MatchHub(repo, objectMapper, testProps(), Runnable::run, buses[0]);

        buses[1] = new RedisMatchEventBus(templateB, objectMapper, null, "krikbuzz:match:", "node-b") {
            @Override
            public void publish(String matchId, String json) {
                publishCount.incrementAndGet();
                try {
                    String env = objectMapper.writeValueAsString(new EventEnvelope("node-b", matchId, json));
                    DefaultMessage msg = new DefaultMessage(
                            ("krikbuzz:match:" + matchId).getBytes(StandardCharsets.UTF_8),
                            env.getBytes(StandardCharsets.UTF_8)
                    );
                    for (RedisMatchEventBus sub : subscribers) sub.onMessage(msg, null);
                } catch (Exception e) {
                    fail(e);
                }
            }
        };
        hubs[1] = new MatchHub(repo, objectMapper, testProps(), Runnable::run, buses[1]);

        // Wire real inbound delivery using production onMessage logic through delegating listeners
        RedisMatchEventBus listenerA = new RedisMatchEventBus(templateA, objectMapper, hubs[0], "krikbuzz:match:", "node-a");
        RedisMatchEventBus listenerB = new RedisMatchEventBus(templateB, objectMapper, hubs[1], "krikbuzz:match:", "node-b");
        subscribers.add(listenerA);
        subscribers.add(listenerB);

        List<String> sentA = Collections.synchronizedList(new ArrayList<>());
        List<String> sentB = Collections.synchronizedList(new ArrayList<>());
        hubs[0].register("demo", 0, mockSession("s-a", sentA));
        hubs[1].register("demo", 0, mockSession("s-b", sentB));

        // Node A simulates ball seq=1 -> delivered locally on A and via pub/sub on B (no self-echo!)
        hubs[0].broadcastBall("demo", ballDto(1));
        // Node B receives a chat message -> delivered locally on B and via pub/sub on A (no self-echo!)
        hubs[1].broadcast("demo", "{\"type\":\"chat\",\"text\":\"Go Hawks!\"}");

        assertEquals(2, publishCount.get(), "Each event must be published exactly once (no re-publish loop)");
        assertEquals(2, sentA.size());
        assertEquals(2, sentB.size());

        JsonNode aBall = objectMapper.readTree(sentA.get(0));
        JsonNode bBall = objectMapper.readTree(sentB.get(0));
        assertEquals(1, aBall.get("seq").asInt());
        assertEquals(1, bBall.get("seq").asInt());
        assertEquals("Go Hawks!", objectMapper.readTree(sentA.get(1)).get("text").asText());
        assertEquals("Go Hawks!", objectMapper.readTree(sentB.get(1)).get("text").asText());

        // Node B's ReplayCache must also have cached ball seq=1 from Redis!
        List<MatchHub.CachedBall> nodeBCache = hubs[1].loadReplayBalls("demo", 0);
        assertEquals(1, nodeBCache.size());
        assertEquals(1, nodeBCache.get(0).seq());
    }

    @Test
    void swallowsRedisPublishErrorAndMalformedInboundMessage() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        when(repo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), any(Pageable.class)))
                .thenReturn(List.of());
        StringRedisTemplate brokenTemplate = mock(StringRedisTemplate.class);
        doThrow(new RuntimeException("redis down")).when(brokenTemplate).convertAndSend(anyString(), anyString());

        MatchHub[] hubHolder = new MatchHub[1];
        RedisMatchEventBus bus = new RedisMatchEventBus(brokenTemplate, objectMapper, null, "krikbuzz:match:", "node-a");
        hubHolder[0] = new MatchHub(repo, objectMapper, testProps(), Runnable::run, bus);

        List<String> sent = Collections.synchronizedList(new ArrayList<>());
        hubHolder[0].register("demo", 0, mockSession("s1", sent));

        assertDoesNotThrow(() -> hubHolder[0].broadcastBall("demo", ballDto(1)));
        assertEquals(1, sent.size(), "Local socket must still receive ball when Redis fails");

        RedisMatchEventBus listener = new RedisMatchEventBus(brokenTemplate, objectMapper, hubHolder[0], "krikbuzz:match:", "node-a");
        DefaultMessage bad = new DefaultMessage("krikbuzz:match:demo".getBytes(StandardCharsets.UTF_8), "not-json".getBytes(StandardCharsets.UTF_8));
        assertDoesNotThrow(() -> listener.onMessage(bad, null));
    }

    @Test
    void parsesStandardAndTlsRedisUris() {
        RedisPubSubConfig.ParsedRedisUri plain = RedisPubSubConfig.parseRedisUri("redis://localhost:6379");
        assertEquals("localhost", plain.host());
        assertEquals(6379, plain.port());
        assertNull(plain.username());
        assertNull(plain.password());
        assertFalse(plain.useSsl());

        RedisPubSubConfig.ParsedRedisUri passOnly = RedisPubSubConfig.parseRedisUri("redis://:s3cr3t@redis.internal:6380");
        assertEquals("redis.internal", passOnly.host());
        assertEquals(6380, passOnly.port());
        assertNull(passOnly.username());
        assertEquals("s3cr3t", passOnly.password());
        assertFalse(passOnly.useSsl());

        RedisPubSubConfig.ParsedRedisUri tls = RedisPubSubConfig.parseRedisUri("rediss://default:tok123@example.upstash.io:6379");
        assertEquals("example.upstash.io", tls.host());
        assertEquals(6379, tls.port());
        assertEquals("default", tls.username());
        assertEquals("tok123", tls.password());
        assertTrue(tls.useSsl());
    }
}
