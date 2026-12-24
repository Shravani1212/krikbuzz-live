package com.krikbuzz.live.ai.quota;

import com.krikbuzz.live.ai.client.GroqClient;
import com.krikbuzz.live.ai.client.LlmClient;
import com.krikbuzz.live.ai.client.LlmRateLimitException;
import com.krikbuzz.live.ai.client.TaskRoutingLlmClient;
import com.krikbuzz.live.ai.controller.AiHealthController;
import com.krikbuzz.live.ai.service.AskService;
import com.krikbuzz.live.ai.service.ModerationService;
import com.krikbuzz.live.match.controller.*;
import com.krikbuzz.live.match.dto.*;
import com.krikbuzz.live.match.entity.*;
import com.krikbuzz.live.match.repository.*;
import com.krikbuzz.live.match.service.*;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DailyQuotaAndRoutingTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void parsesRpdAndRpm429CooldownsCorrectly() {
        String rpdBody = """
                Rate limit reached for model `openai/gpt-oss-20b` on requests per day (RPD):
                Limit 100, Used 100, Requested 1. Please try again in 14m24s.
                """;
        assertEquals("RPD", RateLimitParser.parseLimitType(rpdBody));
        assertEquals("14m24s", RateLimitParser.extractTryAgainText(rpdBody).orElse(""));
        assertEquals((14 * 60 + 24) * 1000L + 5_000L, RateLimitParser.computeCooldownMs(rpdBody, "RPD", 0L));

        String rpmShort = "Rate limit reached on requests per minute (RPM): Limit 10. Please try again in 2.5s.";
        assertEquals("RPM", RateLimitParser.parseLimitType(rpmShort));
        assertEquals(10_000L, RateLimitParser.computeCooldownMs(rpmShort, "RPM", 0L));

        String rpmLong = "Rate limit reached on requests per minute (RPM): Limit 10. Please try again in 27s.";
        assertEquals(27_000L, RateLimitParser.computeCooldownMs(rpmLong, "RPM", 0L));

        assertEquals(7_805_500L, RateLimitParser.parseDurationMs("2h10m5.5s").orElse(0L));
    }

    @Test
    void groqClientReadsDailyHeadersLogsDailyRemainingAndThrowsRpdCooldown() throws Exception {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        ModelQuotaRegistry registry = new ModelQuotaRegistry(clock::get);

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", ex -> {
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.getResponseHeaders().set("x-ratelimit-limit-requests", "100");
            ex.getResponseHeaders().set("x-ratelimit-remaining-requests", "74");
            ex.getResponseHeaders().set("x-ratelimit-reset-requests", "6h30m0s");
            byte[] out = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Clean reply.\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        });
        server.createContext("/rpd429", ex -> {
            ex.getResponseHeaders().set("Content-Type", "application/json");
            ex.getResponseHeaders().set("x-ratelimit-limit-requests", "100");
            ex.getResponseHeaders().set("x-ratelimit-remaining-requests", "0");
            ex.getResponseHeaders().set("x-ratelimit-reset-requests", "14m24s");
            byte[] out = ("{\"error\":{\"code\":\"rate_limit_exceeded\",\"message\":"
                    + "\"Rate limit reached for model openai/gpt-oss-20b on requests per day (RPD): "
                    + "Limit 100, Used 100, Requested 1. Please try again in 14m24s.\"}}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(429, out.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            GroqClient okClient = new GroqClient(mapper, "stub-key", "openai/gpt-oss-20b", base + "/ok", registry, clock::get);
            assertEquals("Clean reply.", okClient.generateText("sys", "hi", Duration.ofSeconds(3)));
            assertEquals(74, registry.effectiveDailyRemaining("groq", "openai/gpt-oss-20b", clock.get()));
            assertEquals(100, registry.effectiveDailyLimit("groq", "openai/gpt-oss-20b"));

            // Verify once-a-minute log includes "LLM daily remaining groq/<model>=N"
            LlmBudget budget = new LlmBudget(9, 5, 4, 25, 6, registry, clock::get);
            Logger budgetLog = (Logger) LoggerFactory.getLogger(LlmBudget.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            budgetLog.addAppender(appender);
            try {
                budget.logLastMinuteUsage();
                assertTrue(appender.list.stream().anyMatch(e ->
                        e.getFormattedMessage().equals("LLM daily remaining groq/openai/gpt-oss-20b=74")));
            } finally {
                budgetLog.detachAppender(appender);
            }

            // RPD 429 throws LlmRateLimitException with 14m24s + 5s cooldown
            GroqClient rpdClient = new GroqClient(mapper, "stub-key", "openai/gpt-oss-20b", base + "/rpd429", registry, clock::get);
            LlmRateLimitException ex = assertThrows(LlmRateLimitException.class,
                    () -> rpdClient.generateText("sys", "hi", Duration.ofSeconds(3)));
            assertEquals("RPD", ex.limitType());
            assertEquals((14 * 60 + 24) * 1000L + 5_000L, ex.cooldownMs());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void enforcesDailyReserveRulesForWicketsSixesFoursSummaryAndPriority() {
        AtomicLong clock = new AtomicLong(1_000L);
        ModelQuotaRegistry registry = new ModelQuotaRegistry(clock::get);

        // remaining=85 (>80%): fours, sixes/wickets, summary, mod/ask all allowed
        registry.updateFromHeaders("groq", "m1", 85, 100, 3_600_000L, clock.get());
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.COMMENTARY, true, 0, 25, 0, 6, clock.get()));
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.COMMENTARY, false, 0, 25, 0, 6, clock.get()));
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.SUMMARY, false, 0, 25, 0, 6, clock.get()));

        // remaining=80 (not >80%, still >60%): fours blocked, sixes/wickets & summary allowed
        registry.updateFromHeaders("groq", "m1", 80, 100, 3_600_000L, clock.get());
        assertFalse(registry.canRunTask("groq", "m1", LlmBudget.Category.COMMENTARY, true, 0, 25, 0, 6, clock.get()));
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.COMMENTARY, false, 0, 25, 0, 6, clock.get()));
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.SUMMARY, false, 0, 25, 0, 6, clock.get()));

        // remaining=60 (at 60% reserve): commentary & summary blocked, mod & ask STILL allowed
        registry.updateFromHeaders("groq", "m1", 60, 100, 3_600_000L, clock.get());
        assertFalse(registry.canRunTask("groq", "m1", LlmBudget.Category.COMMENTARY, false, 0, 25, 0, 6, clock.get()));
        assertFalse(registry.canRunTask("groq", "m1", LlmBudget.Category.SUMMARY, false, 0, 25, 0, 6, clock.get()));
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.MODERATION, false, 0, 25, 0, 6, clock.get()));
        assertTrue(registry.canRunTask("groq", "m1", LlmBudget.Category.ASK, false, 0, 25, 0, 6, clock.get()));

        // Daily caps: commentaryDailyMax=25, summaryDailyMax=6
        registry.updateFromHeaders("groq", "m1", 95, 100, 3_600_000L, clock.get());
        assertFalse(registry.canRunTask("groq", "m1", LlmBudget.Category.COMMENTARY, false, 25, 25, 0, 6, clock.get()));
        assertFalse(registry.canRunTask("groq", "m1", LlmBudget.Category.SUMMARY, false, 0, 25, 6, 6, clock.get()));

        // After reset time expires, daily remaining resets to full dailyLimit=100
        registry.updateFromHeaders("groq", "m1", 1, 100, 60_000L, clock.get());
        clock.addAndGet(61_000L);
        assertEquals(100, registry.effectiveDailyRemaining("groq", "m1", clock.get()));
    }

    @Test
    void perTaskModelRoutingIsolatesCooldownsAndFallsBackToNextModel() throws Exception {
        AtomicLong clock = new AtomicLong(10_000L);
        ModelQuotaRegistry registry = new ModelQuotaRegistry(clock::get);

        LlmClient modelCommentary = mock(LlmClient.class);
        when(modelCommentary.isConfigured()).thenReturn(true);
        when(modelCommentary.model()).thenReturn("model-c");
        when(modelCommentary.generateText(anyString(), anyString(), any()))
                .thenThrow(new LlmRateLimitException("429 RPD", "groq", "model-c", 429, "RPD", 600_000L, "10m"));

        LlmClient modelAsk = mock(LlmClient.class);
        when(modelAsk.isConfigured()).thenReturn(true);
        when(modelAsk.model()).thenReturn("model-a");
        when(modelAsk.generateText(anyString(), anyString(), any())).thenReturn("From model-a");

        TaskRoutingLlmClient router = new TaskRoutingLlmClient(
                Map.of(
                        LlmBudget.Category.COMMENTARY, List.of(
                                new TaskRoutingLlmClient.NamedProvider("groq", modelCommentary),
                                new TaskRoutingLlmClient.NamedProvider("groq", modelAsk)
                        ),
                        LlmBudget.Category.ASK, List.of(
                                new TaskRoutingLlmClient.NamedProvider("groq", modelAsk),
                                new TaskRoutingLlmClient.NamedProvider("groq", modelCommentary)
                        )
                ),
                registry,
                60_000L,
                600_000L,
                clock::get
        );

        // Commentary tries model-c -> RPD 429 puts ONLY model-c in cooldown -> falls back to model-a
        assertEquals("From model-a",
                router.generateTextForTask(LlmBudget.Category.COMMENTARY, "sys", "ball", Duration.ofSeconds(3)));
        assertTrue(registry.isInCooldown("groq", "model-c", clock.get()));
        assertFalse(registry.isInCooldown("groq", "model-a", clock.get()));

        // Ask still uses model-a cleanly without hitting model-c
        assertEquals("From model-a",
                router.generateTextForTask(LlmBudget.Category.ASK, "sys", "score?", Duration.ofSeconds(3)));
        verify(modelCommentary, times(1)).generateText(anyString(), anyString(), any());
        verify(modelAsk, times(2)).generateText(anyString(), anyString(), any());
    }

    @Test
    void moderationSkipsShortAndEmojiMessagesAndCachesNormalizedVerdictsForTenMinutes() throws Exception {
        AtomicLong clock = new AtomicLong(1_000L);
        LlmClient llm = mock(LlmClient.class);
        when(llm.isConfigured()).thenReturn(true);
        when(llm.generateJson(anyString(), anyString(), any()))
                .thenReturn("{\"allowed\":true,\"reason\":\"ok\"}");

        LlmBudget budget = new LlmBudget(20, 5, 4, clock::get);
        ModerationService svc = new ModerationService(llm, budget, mapper, clock::get);

        // Short (<4 chars) and emoji-only messages skip the LLM completely
        assertTrue(svc.moderate("hi").allowed());
        assertTrue(svc.moderate("6!").allowed());
        assertTrue(svc.moderate("🔥🔥🔥🏏").allowed());
        verifyNoInteractions(llm);

        // First normal message calls LLM once; normalized duplicate hits 10-minute cache
        assertTrue(svc.moderate("Great batting today").allowed());
        assertTrue(svc.moderate("  great   BATTING today ").allowed());
        verify(llm, times(1)).generateJson(anyString(), anyString(), any());

        // After 10 minutes + 1 ms, cache expires and LLM is called again
        clock.addAndGet(10 * 60_000L + 1L);
        assertTrue(svc.moderate("great batting today").allowed());
        verify(llm, times(2)).generateJson(anyString(), anyString(), any());
    }

    @Test
    void askCachesAnswersByNormalizedQuestionAndLastSeqForThreeSeconds() throws Exception {
        AtomicLong clock = new AtomicLong(1_000L);
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        LlmClient llm = mock(LlmClient.class);
        when(llm.isConfigured()).thenReturn(false);

        when(matchRepo.findById("demo")).thenReturn(Optional.of(
                new Match("demo", "Royal Hawks vs Storm Riders", "Royal Hawks", "Storm Riders",
                        20, "LIVE", 1, 1, 1, Instant.now())));
        Ball b1 = new Ball("demo", 1, 1, 1, 0, 1, "Aarav Mehta", "Dylan Cole",
                4, 0, ExtraType.NONE, true, false, null, null, Instant.now());
        Ball b2 = new Ball("demo", 1, 2, 1, 0, 2, "Aarav Mehta", "Dylan Cole",
                6, 0, ExtraType.NONE, true, false, null, null, Instant.now());
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1))
                .thenReturn(List.of(b1))
                .thenReturn(List.of(b1))
                .thenReturn(List.of(b1, b2));

        AskService ask = new AskService(matchRepo, ballRepo, new ScoreboardService(), llm,
                new LlmBudget(20, 5, 4, clock::get), mapper, clock::get);

        AskService.AskOutcome first = ask.askDetailed("demo", "What is the score?");
        AskService.AskOutcome cached = ask.askDetailed("demo", "what is the score");
        assertSame(first, cached, "Same normalized question + lastSeq within 3s should return cached outcome");

        // New ball (lastSeq 1 -> 2) busts cache immediately even within 3s
        AskService.AskOutcome updated = ask.askDetailed("demo", "what is the score");
        assertNotSame(first, updated);
        assertTrue(updated.answer().contains("10/0"));
    }

    @Test
    void aiHealthEndpointReturnsQuotasWithoutSecrets() {
        ModelQuotaRegistry registry = new ModelQuotaRegistry(() -> 1_000L);
        registry.updateFromHeaders("groq", "openai/gpt-oss-20b", 73, 100, 3_600_000L, 1_000L);
        LlmBudget budget = new LlmBudget(9, 5, 4, 25, 6, registry, () -> 1_000L);
        budget.tryAcquire(LlmBudget.Category.COMMENTARY);

        AiHealthController controller = new AiHealthController(registry, budget);
        AiHealthController.AiHealthResponse resp = controller.aiHealth();
        assertEquals(1, resp.models().size());
        assertEquals(73, resp.models().get(0).dailyRemaining());
        assertEquals(100, resp.models().get(0).dailyLimit());
        assertEquals(1, resp.countsLastMinute().commentary());
        assertEquals(1, resp.countsToday().commentary());
        assertEquals(25, resp.commentaryDailyMax());
        assertEquals(6, resp.summaryDailyMax());
    }
}
