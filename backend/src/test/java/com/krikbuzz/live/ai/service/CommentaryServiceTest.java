package com.krikbuzz.live.ai.service;

import com.krikbuzz.live.ai.client.GeminiClient;
import com.krikbuzz.live.ai.client.LlmClient;
import com.krikbuzz.live.ai.quota.GeminiRateLimiter;
import com.krikbuzz.live.ai.quota.LlmBudget;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.dto.BallDto;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.entity.ExtraType;
import com.krikbuzz.live.match.service.ScoreboardService;
import com.krikbuzz.live.ws.MatchHub;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CommentaryServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private BallDto ball(int seq, int runsBatter, ExtraType extraType, boolean legal, int ballInOver, boolean wicket) {
        int extras = extraType == ExtraType.NONE ? 0 : 1;
        Ball b = new Ball("demo", 1, seq, 1, 0, ballInOver,
                "Kohli", "Starc", runsBatter, extras, extraType, legal, wicket,
                wicket ? "caught" : null, null, Instant.now());
        ScoreboardService.Scoreboard sb = new ScoreboardService.Scoreboard(
                24, 1, ballInOver, "0." + ballInOver, 12.0, 0, 0);
        return BallDto.from(b, sb, 1_700_000_000_000L, 1_700_000_000_000L);
    }

    @Test
    void detectsHighImpactDeliveries() {
        CommentaryService svc = new CommentaryService(
                mock(BallRepository.class), mock(MatchHub.class), mock(GeminiClient.class),
                new GeminiRateLimiter(10, 2, System::currentTimeMillis), objectMapper,
                Runnable::run, 4, 10_000L, System::currentTimeMillis);

        assertTrue(svc.isHighImpact(ball(1, 0, ExtraType.NONE, true, 1, true)));      // wicket
        assertTrue(svc.isHighImpact(ball(1, 4, ExtraType.NONE, true, 1, false)));     // four
        assertTrue(svc.isHighImpact(ball(1, 6, ExtraType.NONE, true, 1, false)));     // six
        assertFalse(svc.isHighImpact(ball(1, 0, ExtraType.NO_BALL, false, 1, false))); // no-ball -> template_budget
        assertFalse(svc.isHighImpact(ball(1, 0, ExtraType.NONE, true, 6, false)));    // last ball of over -> template_budget
        assertFalse(svc.isHighImpact(ball(4, 1, ExtraType.NONE, true, 2, false)));    // routine 4th ball -> template_budget
        assertFalse(svc.isHighImpact(ball(3, 1, ExtraType.NONE, true, 2, false)));    // routine single
    }

    @Test
    void persistsAttachesAndBroadcastsValidAiCommentary() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        MatchHub hub = mock(MatchHub.class);
        when(hub.connectedCount("demo")).thenReturn(1);
        LlmClient gemini = mock(LlmClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateText(anyString(), anyString(), any()))
                .thenReturn("Kohli crunches Starc for 4 runs, moving the score to 24/1.");

        AtomicLong clock = new AtomicLong(1_000L);
        CommentaryService svc = new CommentaryService(
                repo, hub, gemini, new GeminiRateLimiter(10, 2, clock::get),
                objectMapper, Runnable::run, 4, 10_000L, clock::get);

        svc.enqueue("demo", ball(1, 4, ExtraType.NONE, true, 1, false));

        assertEquals(1, svc.aiCount());
        assertEquals(0, svc.rejectedCount());
        verify(repo).updateCommentary("demo", 1, "Kohli crunches Starc for 4 runs, moving the score to 24/1.");
        verify(hub).attachCommentary("demo", 1, "Kohli crunches Starc for 4 runs, moving the score to 24/1.");

        ArgumentCaptor<String> jsonCap = ArgumentCaptor.forClass(String.class);
        verify(hub).broadcast(eq("demo"), jsonCap.capture());
        JsonNode node = objectMapper.readTree(jsonCap.getValue());
        assertEquals("commentary", node.path("type").asText());
        assertEquals(1, node.path("seq").asInt());
        assertEquals("Kohli crunches Starc for 4 runs, moving the score to 24/1.", node.path("text").asText());
    }

    @Test
    void rejectsUngroundedNumberOrOverlongOutputAndDropsStaleAndQueueFullToTemplate() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        MatchHub hub = mock(MatchHub.class);
        when(hub.connectedCount("demo")).thenReturn(1);
        LlmClient gemini = mock(LlmClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        // Invents "99" which is not in the ball/scoreboard data
        when(gemini.generateText(anyString(), anyString(), any()))
                .thenReturn("Kohli smashes 99th career four off Starc!");

        AtomicLong clock = new AtomicLong(1_000L);
        CommentaryService svc = new CommentaryService(
                repo, hub, gemini, new GeminiRateLimiter(10, 2, clock::get),
                objectMapper, Runnable::run, 4, 10_000L, clock::get);

        svc.enqueue("demo", ball(1, 4, ExtraType.NONE, true, 1, false));
        assertEquals(0, svc.aiCount());
        assertEquals(1, svc.rejectedCount());
        assertEquals(1, svc.templateCount());

        // Overlong (26..35 words) WITH NO sentence break inside 25 words rejected
        doReturn("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty twentyone twentytwo twentythree twentyfour twentyfive twentysix")
                .when(gemini).generateText(anyString(), anyString(), any());
        svc.enqueue("demo", ball(2, 6, ExtraType.NONE, true, 2, false));
        assertEquals(2, svc.rejectedCount());

        // 28 words WITH a sentence boundary within the first 25 words (and a decimal like 0.3) -> trimmed, NOT rejected
        doReturn("Kohli smashes Starc for 6 runs and the score moves to 24/1 after 0.3 overs. Extra filler words continue beyond the limit for testing trimming behavior here now.")
                .when(gemini).generateText(anyString(), anyString(), any());
        svc.enqueue("demo", ball(6, 6, ExtraType.NONE, true, 3, false));
        assertEquals(1, svc.aiCount());
        assertEquals(2, svc.rejectedCount());
        verify(repo).updateCommentary("demo", 6,
                "Kohli smashes Starc for 6 runs and the score moves to 24/1 after 0.3 overs.");

        // >35 words rejected even if it contains a sentence boundary
        doReturn("Kohli hits 4. one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty twentyone twentytwo twentythree twentyfour twentyfive twentysix twentyseven twentyeight twentynine thirty thirtyone thirtytwo thirtythree thirtyfour")
                .when(gemini).generateText(anyString(), anyString(), any());
        svc.enqueue("demo", ball(7, 4, ExtraType.NONE, true, 4, false));
        assertEquals(3, svc.rejectedCount());

        // Stale job (>10s old) skips Gemini completely
        clearInvocations(gemini);
        clock.set(20_000L);
        svc.process("demo", ball(3, 6, ExtraType.NONE, true, 3, false), 5_000L);
        assertEquals(1, svc.staleDroppedCount());
        verifyNoInteractions(gemini);

        // Full queue drops immediately to template and still broadcasts
        Executor fullQueue = cmd -> { throw new RejectedExecutionException("full"); };
        CommentaryService saturated = new CommentaryService(
                repo, hub, gemini, new GeminiRateLimiter(10, 2, clock::get),
                objectMapper, fullQueue, 4, 10_000L, clock::get);
        saturated.enqueue("demo", ball(5, 4, ExtraType.NONE, true, 4, false));
        assertEquals(1, saturated.templateCount());
        assertEquals(1, saturated.rejectedCount());
    }

    @Test
    void skipsLlmWhenNoClientsConnectedAndApplies60sCooldownOn429() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        MatchHub hub = mock(MatchHub.class);
        LlmClient llm = mock(LlmClient.class);
        when(llm.isConfigured()).thenReturn(true);
        AtomicLong clock = new AtomicLong(10_000L);

        CommentaryService svc = new CommentaryService(
                repo, hub, llm, new GeminiRateLimiter(10, 2, clock::get),
                objectMapper, Runnable::run, 4, 10_000L, clock::get);

        // No connected listeners -> skip LLM completely
        when(hub.connectedCount("demo")).thenReturn(0);
        svc.enqueue("demo", ball(1, 4, ExtraType.NONE, true, 1, false));
        verify(llm, never()).generateText(anyString(), anyString(), any());
        assertEquals(1, svc.templateCount());

        // Listener connects; LLM returns HTTP 429 -> triggers 60s cooldown
        when(hub.connectedCount("demo")).thenReturn(1);
        when(llm.generateText(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("Groq HTTP 429 (rate_limit_exceeded): Rate limit reached"));
        svc.enqueue("demo", ball(2, 6, ExtraType.NONE, true, 2, false));
        verify(llm, times(1)).generateText(anyString(), anyString(), any());

        // 5 seconds later: still in cooldown -> skips LLM
        clock.addAndGet(5_000L);
        svc.enqueue("demo", ball(3, 4, ExtraType.NONE, true, 3, false));
        verify(llm, times(1)).generateText(anyString(), anyString(), any());

        // 61 seconds after 429: cooldown expired -> resumes calling LLM
        clock.addAndGet(61_000L);
        doReturn("Kohli hammers Starc for 6 runs, score 24/1.")
                .when(llm).generateText(anyString(), anyString(), any());
        svc.enqueue("demo", ball(4, 6, ExtraType.NONE, true, 4, false));
        verify(llm, times(2)).generateText(anyString(), anyString(), any());
        assertEquals(1, svc.aiCount());
    }

    @Test
    void logsTemplateBudgetForRoutineBallsAndWhenLlmBudgetIsExhausted() throws Exception {
        BallRepository repo = mock(BallRepository.class);
        MatchHub hub = mock(MatchHub.class);
        when(hub.connectedCount("demo")).thenReturn(1);
        LlmClient llm = mock(LlmClient.class);
        when(llm.isConfigured()).thenReturn(true);
        when(llm.generateText(anyString(), anyString(), any()))
                .thenReturn("Kohli hits Starc for 4 runs. Score 24/1.");

        AtomicLong clock = new AtomicLong(1_000L);
        LlmBudget budget = new LlmBudget(9, 5, 4, clock::get);
        CommentaryService svc = new CommentaryService(
                repo, hub, llm, budget, objectMapper, Runnable::run, 4, 10_000L, clock::get);

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(CommentaryService.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            // Routine ball -> template_budget, zero LLM calls
            svc.enqueue("demo", ball(4, 1, ExtraType.NONE, true, 2, false));
            verify(llm, never()).generateText(anyString(), anyString(), any());

            // 4 high-impact balls consume commentary cap (4/min)
            for (int i = 1; i <= 4; i++) {
                svc.enqueue("demo", ball(10 + i, 4, ExtraType.NONE, true, i, false));
            }
            verify(llm, times(4)).generateText(anyString(), anyString(), any());

            // 5th high-impact ball hits budget -> template_budget, LLM not called
            svc.enqueue("demo", ball(15, 6, ExtraType.NONE, true, 5, false));
            verify(llm, times(4)).generateText(anyString(), anyString(), any());

            assertTrue(appender.list.stream()
                    .anyMatch(e -> e.getFormattedMessage().contains("commentary path=template_budget seq=4 ")));
            assertTrue(appender.list.stream()
                    .anyMatch(e -> e.getFormattedMessage().contains("commentary path=template_budget seq=15 ")));
        } finally {
            logger.detachAppender(appender);
        }
    }
}
