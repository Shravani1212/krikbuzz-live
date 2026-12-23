package com.krikbuzz.live.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.match.Ball;
import com.krikbuzz.live.match.BallDto;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.match.ExtraType;
import com.krikbuzz.live.match.ScoreboardService;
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

        assertTrue(svc.isHighImpact(ball(1, 0, ExtraType.NONE, true, 1, true)));     // wicket
        assertTrue(svc.isHighImpact(ball(1, 4, ExtraType.NONE, true, 1, false)));    // four
        assertTrue(svc.isHighImpact(ball(1, 6, ExtraType.NONE, true, 1, false)));    // six
        assertTrue(svc.isHighImpact(ball(1, 0, ExtraType.NO_BALL, false, 1, false))); // no-ball
        assertTrue(svc.isHighImpact(ball(1, 0, ExtraType.NONE, true, 6, false)));    // last ball of over
        assertTrue(svc.isHighImpact(ball(4, 1, ExtraType.NONE, true, 2, false)));    // every 4th ball
        assertFalse(svc.isHighImpact(ball(3, 1, ExtraType.NONE, true, 2, false)));   // routine single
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

        // Overlong (>25 words) output rejected
        doReturn("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty twentyone twentytwo twentythree twentyfour twentyfive twentysix")
                .when(gemini).generateText(anyString(), anyString(), any());
        svc.enqueue("demo", ball(2, 6, ExtraType.NONE, true, 2, false));
        assertEquals(2, svc.rejectedCount());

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
}
