package com.krikbuzz.live.match.service;

import com.krikbuzz.live.match.controller.MatchController;
import com.krikbuzz.live.match.entity.Match;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.repository.MatchRepository;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.common.exception.GlobalExceptionHandler;
import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.config.ReplayConnectionGuard;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class MatchConcurrencyTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private AppProperties testProps() {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/test", "u", "p", 15),
                new AppProperties.Security("12345678901234567890123456789012", 3600, "a@b.com", "pw"),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash"),
                new AppProperties.Simulator(false, 2000, 1500, 20,
                        new AppProperties.Simulator.DemoMatch("demo", "Royal Hawks vs Storm Riders", "Royal Hawks", "Storm Riders")),
                new AppProperties.WebSocket(5000, 65536, 500, 500, 500, 25000L)
        );
    }

    private Match demoMatch() {
        return new Match("demo", "Royal Hawks vs Storm Riders", "Royal Hawks", "Storm Riders",
                20, "LIVE", 2, 1, 5, Instant.parse("2026-12-23T06:00:00Z"));
    }

    private ScoreboardService.Scoreboard sampleScoreboard(int runs, int wickets, int legalBalls) {
        return new ScoreboardService.Scoreboard(runs, wickets, legalBalls,
                (legalBalls / 6) + "." + (legalBalls % 6), 8.40, 1, 0);
    }

    private MockMvc buildMvc(MatchSnapshotStore store, MatchRepository matchRepo, BallRepository ballRepo) {
        ReplayConnectionGuard guard = new ReplayConnectionGuard(4, 2000L);
        MatchService service = new MatchService(matchRepo, ballRepo, new ScoreboardService(), objectMapper, store, guard);
        MatchController controller = new MatchController(service, testProps());
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void hundredConcurrentGetMatchesReturn200WithP95Under200msAndZeroDbReads() throws Exception {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchSnapshotStore store = new MatchSnapshotStore(matchRepo, ballRepo, new ScoreboardService(), objectMapper);
        store.updateAfterBall(demoMatch(), sampleScoreboard(42, 1, 30), 31,
                List.of("Aarav Mehta", "Kabir Nair"), "Dylan Cole");

        MockMvc mvc = buildMvc(store, matchRepo, ballRepo);

        // Warm up once
        mvc.perform(get("/api/matches")).andExpect(status().isOk());
        clearInvocations(matchRepo, ballRepo);

        int concurrency = 100;
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(concurrency);
        List<Long> latenciesMs = Collections.synchronizedList(new ArrayList<>(concurrency));
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        try {
            for (int i = 0; i < concurrency; i++) {
                pool.submit(() -> {
                    try {
                        startGate.await();
                        long t0 = System.nanoTime();
                        MvcResult res = mvc.perform(get("/api/matches")).andReturn();
                        long ms = (System.nanoTime() - t0) / 1_000_000L;
                        latenciesMs.add(ms);

                        assertEquals(200, res.getResponse().getStatus());
                        assertNotNull(res.getResponse().getHeader("ETag"));
                        String cc = res.getResponse().getHeader("Cache-Control");
                        assertNotNull(cc);
                        assertTrue(cc.contains("max-age=1"), "Expected max-age=1, got: " + cc);
                        JsonNode root = objectMapper.readTree(res.getResponse().getContentAsByteArray());
                        assertEquals("demo", root.path("matches").get(0).path("id").asText());
                        assertEquals(42, root.path("matches").get(0).path("scoreboard").path("runs").asInt());
                        assertEquals(31, root.path("matches").get(0).path("lastSeq").asInt());
                    } catch (Throwable t) {
                        failures.add(t);
                    } finally {
                        doneGate.countDown();
                    }
                });
            }
            startGate.countDown();
            assertTrue(doneGate.await(15, TimeUnit.SECONDS), "Timed out waiting for 100 concurrent requests");
        } finally {
            pool.shutdownNow();
        }

        assertTrue(failures.isEmpty(), "Failures occurred: " + failures);
        assertEquals(concurrency, latenciesMs.size());

        List<Long> sorted = new ArrayList<>(latenciesMs);
        Collections.sort(sorted);
        long p50 = sorted.get((int) Math.ceil(sorted.size() * 0.50) - 1);
        long p95 = sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1);
        long max = sorted.get(sorted.size() - 1);
        System.out.printf("[100-concurrent GET /api/matches] min=%dms p50=%dms p95=%dms max=%dms%n",
                sorted.get(0), p50, p95, max);

        assertTrue(p95 < 200L, "Expected p95 < 200ms, got " + p95 + "ms");
        verifyNoInteractions(matchRepo, ballRepo);
    }

    @Test
    void etagReturns304AndUpdatesAfterBallCommitWithoutDbCall() throws Exception {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchSnapshotStore store = new MatchSnapshotStore(matchRepo, ballRepo, new ScoreboardService(), objectMapper);
        Match match = demoMatch();
        store.updateAfterBall(match, sampleScoreboard(42, 1, 30), 31,
                List.of("Aarav Mehta", "Kabir Nair"), "Dylan Cole");

        MockMvc mvc = buildMvc(store, matchRepo, ballRepo);

        MvcResult first = mvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andReturn();
        String etag1 = first.getResponse().getHeader("ETag");
        byte[] bytes1 = first.getResponse().getContentAsByteArray();

        // Repeated call returns exact same cached byte[] reference
        assertSame(store.getListResponse().jsonBytes(), store.getListResponse().jsonBytes());

        // Conditional request returns 304 Not Modified
        mvc.perform(get("/api/matches").header("If-None-Match", etag1))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", etag1));

        // After next ball commits, cached JSON and ETag change immediately
        store.updateAfterBall(match, sampleScoreboard(46, 1, 31), 32,
                List.of("Aarav Mehta", "Kabir Nair"), "Dylan Cole");
        MvcResult after = mvc.perform(get("/api/matches").header("If-None-Match", etag1))
                .andExpect(status().isOk())
                .andReturn();
        String etag2 = after.getResponse().getHeader("ETag");
        assertNotEquals(etag1, etag2);
        assertNotEquals(new String(bytes1), after.getResponse().getContentAsString());

        // GET /api/matches/{id} works from snapshot and returns 404 for unknown
        mvc.perform(get("/api/matches/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("demo"))
                .andExpect(jsonPath("$.scoreboard.runs").value(46));
        mvc.perform(get("/api/matches/missing-id"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(matchRepo, ballRepo);
    }

    @Test
    void scheduledRefreshKeepsLastSnapshotOnPoolPressure() throws Exception {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchSnapshotStore store = new MatchSnapshotStore(matchRepo, ballRepo, new ScoreboardService(), objectMapper);
        store.updateAfterBall(demoMatch(), sampleScoreboard(55, 2, 36), 37,
                List.of("Vivaan Rao", "Kabir Nair"), "Nathan Price");

        when(matchRepo.findAll()).thenThrow(new CannotGetJdbcConnectionException("pool exhausted"));
        assertDoesNotThrow(store::refreshFromDb);

        MockMvc mvc = buildMvc(store, matchRepo, ballRepo);
        mvc.perform(get("/api/matches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matches[0].scoreboard.runs").value(55))
                .andExpect(jsonPath("$.matches[0].lastSeq").value(37));
    }

    @Test
    void replayConnectionGuardCapsConcurrencyAndLogsSlowWait() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(ReplayConnectionGuard.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ReplayConnectionGuard guard = new ReplayConnectionGuard(2, 1000L);
            assertTrue(guard.tryAcquire("r1"));
            assertTrue(guard.tryAcquire("r2"));
            assertEquals(0, guard.availablePermits());

            ExecutorService exec = Executors.newSingleThreadExecutor();
            try {
                Future<Boolean> waiter = exec.submit(() -> guard.tryAcquire("r3"));
                Thread.sleep(260L); // force wait > 200ms threshold
                guard.release();
                assertTrue(waiter.get(2, TimeUnit.SECONDS));
                guard.release();
                guard.release();
            } finally {
                exec.shutdownNow();
            }
            assertEquals(2, guard.availablePermits());
            assertTrue(appender.list.stream().anyMatch(
                    e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("Replay pool wait exceeded 200ms")),
                    "Expected WARN log when replay guard wait exceeds 200ms");
        } finally {
            logger.detachAppender(appender);
        }
    }
}
