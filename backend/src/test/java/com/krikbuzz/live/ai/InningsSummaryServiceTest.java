package com.krikbuzz.live.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.match.BallRepository;
import com.krikbuzz.live.ws.MatchHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InningsSummaryServiceTest {

    private BallRepository ballRepository;
    private InningsSummaryRepository summaryRepository;
    private GeminiClient geminiClient;
    private GeminiRateLimiter rateLimiter;
    private MatchHub matchHub;
    private ObjectMapper objectMapper;
    private InningsSummaryService service;

    @BeforeEach
    void setUp() {
        ballRepository = mock(BallRepository.class);
        summaryRepository = mock(InningsSummaryRepository.class);
        geminiClient = mock(GeminiClient.class);
        rateLimiter = mock(GeminiRateLimiter.class);
        matchHub = mock(MatchHub.class);
        objectMapper = new ObjectMapper().findAndRegisterModules();

        when(rateLimiter.tryAcquire(any())).thenReturn(true);
        when(summaryRepository.existsByMatchIdAndGameNumberAndInnings("demo", 1, 1)).thenReturn(false);
        when(summaryRepository.save(any(InningsSummary.class))).thenAnswer(inv -> inv.getArgument(0));

        service = new InningsSummaryService(
                ballRepository, summaryRepository, geminiClient, rateLimiter, matchHub, objectMapper, Runnable::run
        );
    }

    private void stubTypicalInningsFacts() {
        BallRepository.InningsTotalsRow totals = mock(BallRepository.InningsTotalsRow.class);
        when(totals.getBallCount()).thenReturn(122L);
        when(totals.getTotalRuns()).thenReturn(165L);
        when(totals.getWickets()).thenReturn(6L);
        when(totals.getLegalBalls()).thenReturn(120L);
        when(totals.getFours()).thenReturn(14L);
        when(totals.getSixes()).thenReturn(7L);
        when(totals.getExtras()).thenReturn(9L);
        when(totals.getWides()).thenReturn(6L);
        when(totals.getNoBalls()).thenReturn(3L);
        when(ballRepository.findInningsTotals("demo", 1, 1)).thenReturn(totals);

        BallRepository.BatterSummaryRow b1 = mock(BallRepository.BatterSummaryRow.class);
        when(b1.getPlayer()).thenReturn("Virat Kohli");
        when(b1.getRuns()).thenReturn(68L);
        when(b1.getBalls()).thenReturn(42L);
        when(ballRepository.findBatterSummaries("demo", 1, 1)).thenReturn(List.of(b1));

        BallRepository.BowlerSummaryRow bo1 = mock(BallRepository.BowlerSummaryRow.class);
        when(bo1.getPlayer()).thenReturn("Pat Cummins");
        when(bo1.getWickets()).thenReturn(3L);
        when(bo1.getRunsConceded()).thenReturn(28L);
        when(bo1.getLegalBalls()).thenReturn(24L);
        when(ballRepository.findBowlerSummaries("demo", 1, 1)).thenReturn(List.of(bo1));

        BallRepository.OverSummaryRow ov = mock(BallRepository.OverSummaryRow.class);
        when(ov.getOverNumber()).thenReturn(18);
        when(ov.getRuns()).thenReturn(21L);
        when(ballRepository.findOverSummaries("demo", 1, 1)).thenReturn(List.of(ov));
    }

    @Test
    void usesGroundedAiHighlightsWhenValidAndBroadcasts() throws Exception {
        stubTypicalInningsFacts();
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateJson(anyString(), anyString(), any())).thenReturn("""
                {"highlights": [
                  "Innings 1 finished on 165/6 in 20.0 overs with 14 fours and 7 sixes.",
                  "Virat Kohli top scored with 68 runs from 42 balls.",
                  "Pat Cummins took 3/28 while over 18 produced 21 runs."
                ]}
                """);

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isPresent());
        assertEquals("ai", res.get().source());
        assertEquals(3, res.get().highlights().size());

        ArgumentCaptor<String> jsonCap = ArgumentCaptor.forClass(String.class);
        verify(matchHub).broadcast(eq("demo"), jsonCap.capture());
        assertTrue(jsonCap.getValue().contains("\"type\":\"innings_summary\""));
        assertTrue(jsonCap.getValue().contains("Virat Kohli"));
        verify(summaryRepository).save(any(InningsSummary.class));
    }

    @Test
    void fallsBackToTemplatesWhenGeminiInventsNumber() throws Exception {
        stubTypicalInningsFacts();
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateJson(anyString(), anyString(), any())).thenReturn("""
                {"highlights": [
                  "Innings 1 finished on 165/6 in 20.0 overs.",
                  "Virat Kohli hit a blistering 99 runs.",
                  "Pat Cummins grabbed 3 wickets."
                ]}
                """);

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isPresent());
        assertEquals("template", res.get().source());
        assertEquals(3, res.get().highlights().size());
        assertFalse(String.join(" ", res.get().highlights()).contains("99"));
        assertTrue(String.join(" ", res.get().highlights()).contains("68"));
    }

    @Test
    void fallsBackToTemplatesWhenGeminiInventsPlayerName() throws Exception {
        stubTypicalInningsFacts();
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateJson(anyString(), anyString(), any())).thenReturn("""
                {"highlights": [
                  "Innings 1 ended at 165/6 in 20.0 overs.",
                  "Rohit Sharma smashed 68 runs.",
                  "Pat Cummins claimed 3/28."
                ]}
                """);

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isPresent());
        assertEquals("template", res.get().source());
        assertFalse(String.join(" ", res.get().highlights()).contains("Rohit"));
        assertTrue(String.join(" ", res.get().highlights()).contains("Virat Kohli"));
    }

    @Test
    void fallsBackToTemplatesWhenHighlightCountIsNotThree() throws Exception {
        stubTypicalInningsFacts();
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateJson(anyString(), anyString(), any())).thenReturn("""
                {"highlights": [
                  "Innings 1 ended at 165/6.",
                  "Virat Kohli scored 68."
                ]}
                """);

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isPresent());
        assertEquals("template", res.get().source());
        assertEquals(3, res.get().highlights().size());
    }

    @Test
    void fallsBackToTemplatesWhenGeminiThrowsOrKeyMissing() throws Exception {
        stubTypicalInningsFacts();
        when(geminiClient.isConfigured()).thenReturn(true);
        when(geminiClient.generateJson(anyString(), anyString(), any())).thenThrow(new RuntimeException("timeout"));

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isPresent());
        assertEquals("template", res.get().source());
        assertEquals(3, res.get().highlights().size());
        assertTrue(res.get().highlights().get(0).contains("165/6"));
        assertTrue(res.get().highlights().get(0).contains("9 extras (6 wides, 3 no-balls)"));
    }

    @Test
    void skipsWhenSummaryAlreadyExistsForIdempotency() {
        when(summaryRepository.existsByMatchIdAndGameNumberAndInnings("demo", 1, 1)).thenReturn(true);

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isEmpty());
        verify(ballRepository, never()).findInningsTotals(anyString(), anyInt(), anyInt());
        verify(summaryRepository, never()).save(any());
        verify(matchHub, never()).broadcast(anyString(), anyString());
    }

    @Test
    void skipsEmptyInningsWithoutSavingOrBroadcasting() {
        BallRepository.InningsTotalsRow totals = mock(BallRepository.InningsTotalsRow.class);
        when(totals.getBallCount()).thenReturn(0L);
        when(ballRepository.findInningsTotals("demo", 1, 1)).thenReturn(totals);

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isEmpty());
        verify(summaryRepository, never()).save(any());
        verify(matchHub, never()).broadcast(anyString(), anyString());
    }

    @Test
    void templateListsAllTiedTopScorers() {
        stubTypicalInningsFacts();
        when(geminiClient.isConfigured()).thenReturn(false);

        BallRepository.BatterSummaryRow b1 = mock(BallRepository.BatterSummaryRow.class);
        when(b1.getPlayer()).thenReturn("Virat Kohli");
        when(b1.getRuns()).thenReturn(50L);
        when(b1.getBalls()).thenReturn(35L);
        BallRepository.BatterSummaryRow b2 = mock(BallRepository.BatterSummaryRow.class);
        when(b2.getPlayer()).thenReturn("Shubman Gill");
        when(b2.getRuns()).thenReturn(50L);
        when(b2.getBalls()).thenReturn(38L);
        when(ballRepository.findBatterSummaries("demo", 1, 1)).thenReturn(List.of(b1, b2));

        Optional<InningsSummaryService.InningsSummaryDto> res = service.generateAndBroadcast("demo", 1, 1);
        assertTrue(res.isPresent());
        String line2 = res.get().highlights().get(1);
        assertTrue(line2.contains("tied on 50 runs"));
        assertTrue(line2.contains("Virat Kohli"));
        assertTrue(line2.contains("Shubman Gill"));
    }
}
