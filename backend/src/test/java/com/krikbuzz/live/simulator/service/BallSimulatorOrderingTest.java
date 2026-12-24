package com.krikbuzz.live.simulator.service;

import com.krikbuzz.live.match.controller.*;
import com.krikbuzz.live.match.dto.*;
import com.krikbuzz.live.match.entity.*;
import com.krikbuzz.live.match.repository.*;
import com.krikbuzz.live.match.service.*;

import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.prediction.service.PredictionService;
import com.krikbuzz.live.ws.MatchHub;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BallSimulatorOrderingTest {

    private AppProperties props() {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/test", "u", "p", 5),
                new AppProperties.Security("12345678901234567890123456789012", 3600, "", ""),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash"),
                new AppProperties.Simulator(false, 2000, 1500, 20,
                        new AppProperties.Simulator.DemoMatch("demo", "Demo", "A", "B")),
                new AppProperties.WebSocket(5000, 65536, 500, 500, 25000L)
        );
    }

    private TransactionTemplate directTx() {
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });
        return tx;
    }

    @Test
    void broadcastsBallStrictlyBeforeScoringAndHandlesScoringFailure() {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchHub matchHub = mock(MatchHub.class);
        PredictionService predictionService = mock(PredictionService.class);

        Match match = new Match("demo", "Demo", "A", "B", 20, "LIVE", 1, 1, 0, Instant.now());
        when(matchRepo.findByIdForUpdate("demo")).thenReturn(Optional.of(match));
        when(ballRepo.findMaxSeqByMatchId("demo")).thenReturn(5);
        when(ballRepo.saveAndFlush(any(Ball.class))).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any(Match.class))).thenAnswer(inv -> inv.getArgument(0));

        // 5 legal balls already bowled in over 0 -> next legal delivery completes the over
        List<Ball> fiveBalls = List.of(
                new Ball("demo", 1, 1, 1, 0, 1, "A", "B", 1, 0, ExtraType.NONE, true, false, null, null, Instant.now()),
                new Ball("demo", 1, 2, 1, 0, 2, "A", "B", 1, 0, ExtraType.NONE, true, false, null, null, Instant.now()),
                new Ball("demo", 1, 3, 1, 0, 3, "A", "B", 1, 0, ExtraType.NONE, true, false, null, null, Instant.now()),
                new Ball("demo", 1, 4, 1, 0, 4, "A", "B", 1, 0, ExtraType.NONE, true, false, null, null, Instant.now()),
                new Ball("demo", 1, 5, 1, 0, 5, "A", "B", 1, 0, ExtraType.NONE, true, false, null, null, Instant.now())
        );
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1)).thenReturn(fiveBalls);

        doThrow(new RuntimeException("boom")).when(predictionService)
                .scoreOverAndBroadcast(eq("demo"), eq(1), eq(1), eq(0));

        BallSimulator simulator = new BallSimulator(
                matchRepo, ballRepo, new ScoreboardService(), directTx(), matchHub, predictionService, props());

        // Loop until a legal delivery (non-wide/non-no-ball) completes the over.
        BallDto dto = null;
        for (int i = 0; i < 100; i++) {
            dto = simulator.step("demo");
            if (dto.legal()) {
                break;
            }
        }
        assertNotNull(dto);
        assertTrue(dto.legal());
        assertEquals(6, dto.ballInOver());
        assertTrue(dto.createdTs() > 0);
        assertTrue(dto.serverTs() >= dto.createdTs());

        // Ball broadcast MUST happen strictly before scoring/leaderboard broadcast.
        InOrder order = inOrder(matchHub, predictionService);
        order.verify(matchHub).broadcastBall(eq("demo"), eq(dto));
        order.verify(predictionService).scoreOverAndBroadcast("demo", 1, 1, 0);
    }

    @Test
    void doesNotScoreOnMidOverBall() {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchHub matchHub = mock(MatchHub.class);
        PredictionService predictionService = mock(PredictionService.class);

        Match match = new Match("demo", "Demo", "A", "B", 20, "LIVE", 1, 1, 0, Instant.now());
        when(matchRepo.findByIdForUpdate("demo")).thenReturn(Optional.of(match));
        when(ballRepo.findMaxSeqByMatchId("demo")).thenReturn(0);
        when(ballRepo.saveAndFlush(any(Ball.class))).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepo.save(any(Match.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1)).thenReturn(List.of());

        BallSimulator simulator = new BallSimulator(
                matchRepo, ballRepo, new ScoreboardService(), directTx(), matchHub, predictionService, props());

        BallDto dto = simulator.step("demo");
        assertNotNull(dto);
        verify(matchHub).broadcastBall(eq("demo"), eq(dto));
        verifyNoInteractions(predictionService);
    }
}
