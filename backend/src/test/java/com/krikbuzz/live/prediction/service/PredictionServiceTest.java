package com.krikbuzz.live.prediction.service;

import com.krikbuzz.live.match.controller.*;
import com.krikbuzz.live.match.dto.*;
import com.krikbuzz.live.match.entity.*;
import com.krikbuzz.live.match.repository.*;
import com.krikbuzz.live.match.service.*;
import com.krikbuzz.live.prediction.dto.PredictionRequest;
import com.krikbuzz.live.prediction.entity.Bucket;
import com.krikbuzz.live.prediction.entity.Prediction;
import com.krikbuzz.live.prediction.repository.PredictionRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.common.exception.ApiException;
import com.krikbuzz.live.ws.MatchHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PredictionServiceTest {

    private PredictionRepository predictionRepository;
    private MatchRepository matchRepository;
    private BallRepository ballRepository;
    private MatchHub matchHub;
    private PredictionService service;

    @BeforeEach
    void setUp() {
        predictionRepository = mock(PredictionRepository.class);
        matchRepository = mock(MatchRepository.class);
        ballRepository = mock(BallRepository.class);
        matchHub = mock(MatchHub.class);

        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });

        service = new PredictionService(
                predictionRepository,
                matchRepository,
                ballRepository,
                new ScoreboardService(),
                tx,
                matchHub,
                new ObjectMapper().findAndRegisterModules()
        );
    }

    private Match liveMatch(String id, int gameNumber, int innings, int oversPerInnings) {
        return new Match(id, "Demo", "India XI", "Australia XI",
                oversPerInnings, "LIVE", gameNumber, innings, 0, Instant.now());
    }

    private Ball ball(int seq, int gameNumber, int innings, int over, int ballInOver,
                      int runsBatter, int extras, ExtraType type, boolean legal, boolean wicket) {
        return new Ball("demo", gameNumber, seq, innings, over, ballInOver,
                "Kohli", "Starc", runsBatter, extras, type, legal, wicket,
                wicket ? "caught" : null, null, Instant.now());
    }

    @Test
    void bucketValidationAndScoringMatrix() {
        assertEquals(Bucket.LOW, Bucket.fromLabel("0-5"));
        assertEquals(Bucket.MID, Bucket.fromLabel("6-10"));
        assertEquals(Bucket.HIGH, Bucket.fromLabel("11+"));
        assertNull(Bucket.fromLabel("0-4"));
        assertNull(Bucket.fromLabel("12+"));
        assertNull(Bucket.fromLabel(""));
        assertNull(Bucket.fromLabel(null));

        assertEquals(Bucket.LOW, Bucket.fromRuns(0));
        assertEquals(Bucket.LOW, Bucket.fromRuns(5));
        assertEquals(Bucket.MID, Bucket.fromRuns(6));
        assertEquals(Bucket.MID, Bucket.fromRuns(10));
        assertEquals(Bucket.HIGH, Bucket.fromRuns(11));
        assertEquals(Bucket.HIGH, Bucket.fromRuns(24));

        // Exact = 10, adjacent = 3, miss = 0
        assertEquals(10, Bucket.LOW.scoreAgainst(Bucket.LOW));
        assertEquals(3, Bucket.LOW.scoreAgainst(Bucket.MID));
        assertEquals(0, Bucket.LOW.scoreAgainst(Bucket.HIGH));
        assertEquals(3, Bucket.MID.scoreAgainst(Bucket.LOW));
        assertEquals(10, Bucket.MID.scoreAgainst(Bucket.MID));
        assertEquals(3, Bucket.MID.scoreAgainst(Bucket.HIGH));
        assertEquals(0, Bucket.HIGH.scoreAgainst(Bucket.LOW));
        assertEquals(3, Bucket.HIGH.scoreAgainst(Bucket.MID));
        assertEquals(10, Bucket.HIGH.scoreAgainst(Bucket.HIGH));
    }

    @Test
    void rejectsInvalidBucketInningsAndOver() {
        UUID userId = UUID.randomUUID();
        Match match = liveMatch("demo", 1, 1, 5);
        when(matchRepository.findByIdForUpdate("demo")).thenReturn(Optional.of(match));

        ApiException badBucket = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(1, 0, "0-4")));
        assertEquals(HttpStatus.BAD_REQUEST, badBucket.getStatus());
        assertEquals("INVALID_BUCKET", badBucket.getCode());

        ApiException badInnings = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(3, 0, "0-5")));
        assertEquals(HttpStatus.BAD_REQUEST, badInnings.getStatus());
        assertEquals("INVALID_INNINGS", badInnings.getCode());

        ApiException negOver = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(1, -1, "6-10")));
        assertEquals(HttpStatus.BAD_REQUEST, negOver.getStatus());
        assertEquals("INVALID_OVER", negOver.getCode());

        ApiException highOver = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(1, 5, "11+")));
        assertEquals(HttpStatus.BAD_REQUEST, highOver.getStatus());
        assertEquals("INVALID_OVER", highOver.getCode());
    }

    @Test
    void locksOverOnceFirstDeliveryIsWide() {
        UUID userId = UUID.randomUUID();
        Match match = liveMatch("demo", 1, 1, 20);
        when(matchRepository.findByIdForUpdate("demo")).thenReturn(Optional.of(match));
        // Wide delivery exists for over 2 -> over is locked immediately
        when(ballRepository.existsByMatchIdAndGameNumberAndInningsAndOverNumber("demo", 1, 1, 2))
                .thenReturn(true);

        ApiException ex = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(1, 2, "6-10")));
        assertEquals(HttpStatus.CONFLICT, ex.getStatus());
        assertEquals("OVER_LOCKED", ex.getCode());
        verify(predictionRepository, never()).saveAndFlush(any());
    }

    @Test
    void locksPastInningsAndEndedInningsButAllowsFutureOvers() {
        UUID userId = UUID.randomUUID();
        Match match = liveMatch("demo", 1, 2, 5);
        when(matchRepository.findByIdForUpdate("demo")).thenReturn(Optional.of(match));

        // Past innings (1 < 2) -> locked
        ApiException past = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(1, 4, "0-5")));
        assertEquals("OVER_LOCKED", past.getCode());

        // Current innings ended via 10 wickets -> locked
        List<Ball> tenWickets = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            tenWickets.add(ball(i, 1, 2, i / 6, (i - 1) % 6 + 1, 0, 0, ExtraType.NONE, true, true));
        }
        when(ballRepository.existsByMatchIdAndGameNumberAndInningsAndOverNumber("demo", 1, 2, 3))
                .thenReturn(false);
        when(ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 2))
                .thenReturn(tenWickets);

        ApiException ended = assertThrows(ApiException.class,
                () -> service.createPrediction("demo", userId, new PredictionRequest(2, 3, "6-10")));
        assertEquals("OVER_LOCKED", ended.getCode());

        // Future innings 2 over while innings 1 is still live -> allowed
        Match innings1Match = liveMatch("demo", 1, 1, 5);
        when(matchRepository.findByIdForUpdate("demo")).thenReturn(Optional.of(innings1Match));
        when(ballRepository.existsByMatchIdAndGameNumberAndInningsAndOverNumber("demo", 1, 2, 0))
                .thenReturn(false);
        when(predictionRepository.saveAndFlush(any(Prediction.class))).thenAnswer(inv -> inv.getArgument(0));

        PredictionService.PredictionDto created = service.createPrediction(
                "demo", userId, new PredictionRequest(2, 0, "11+"));
        assertEquals(2, created.innings());
        assertEquals(0, created.over());
        assertEquals("11+", created.bucket());
        assertEquals("PENDING", created.outcome());
        assertNull(created.points());
    }

    @Test
    void duplicateAndConcurrentDuplicateReturnAlreadyPredicted() throws Exception {
        UUID userId = UUID.randomUUID();
        Match match = liveMatch("demo", 1, 1, 20);
        when(matchRepository.findByIdForUpdate("demo")).thenReturn(Optional.of(match));
        when(ballRepository.existsByMatchIdAndGameNumberAndInningsAndOverNumber("demo", 1, 1, 1))
                .thenReturn(false);
        when(ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1))
                .thenReturn(List.of());

        Set<String> uniqueKeys = ConcurrentHashMap.newKeySet();
        when(predictionRepository.saveAndFlush(any(Prediction.class))).thenAnswer(inv -> {
            Prediction p = inv.getArgument(0);
            String key = p.getMatchId() + ":" + p.getGameNumber() + ":" + p.getUserId()
                    + ":" + p.getInnings() + ":" + p.getOverNumber();
            if (!uniqueKeys.add(key)) {
                throw new DataIntegrityViolationException("uq_predictions_user_over");
            }
            return p;
        });

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger createdCount = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();

        ExecutorService exec = Executors.newFixedThreadPool(2);
        try {
            Runnable task = () -> {
                ready.countDown();
                try {
                    go.await(5, TimeUnit.SECONDS);
                    service.createPrediction("demo", userId, new PredictionRequest(1, 1, "6-10"));
                    createdCount.incrementAndGet();
                } catch (ApiException ex) {
                    if (ex.getStatus() == HttpStatus.CONFLICT && "ALREADY_PREDICTED".equals(ex.getCode())) {
                        conflictCount.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };
            Future<?> f1 = exec.submit(task);
            Future<?> f2 = exec.submit(task);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            f1.get(5, TimeUnit.SECONDS);
            f2.get(5, TimeUnit.SECONDS);
        } finally {
            exec.shutdownNow();
        }

        assertEquals(1, createdCount.get());
        assertEquals(1, conflictCount.get());
    }

    @Test
    void scoresOverWithWidesAndNoBallsIncludingExactAdjacentAndMissAndIsIdempotent() {
        // Total runs = (0+1 wide) + (2+1 no-ball) + 4 + 1 + 0 + 0 + 1 + 2 = 12 -> bucket "11+"
        List<Ball> overBalls = List.of(
                ball(1, 1, 1, 0, 0, 0, 1, ExtraType.WIDE, false, false),
                ball(2, 1, 1, 0, 0, 2, 1, ExtraType.NO_BALL, false, false),
                ball(3, 1, 1, 0, 1, 4, 0, ExtraType.NONE, true, false),
                ball(4, 1, 1, 0, 2, 1, 0, ExtraType.NONE, true, false),
                ball(5, 1, 1, 0, 3, 0, 0, ExtraType.NONE, true, true),
                ball(6, 1, 1, 0, 4, 0, 0, ExtraType.NONE, true, false),
                ball(7, 1, 1, 0, 5, 1, 0, ExtraType.NONE, true, false),
                ball(8, 1, 1, 0, 6, 2, 0, ExtraType.NONE, true, false)
        );
        when(ballRepository.findByMatchIdAndGameNumberAndInningsAndOverNumberOrderBySeqAsc("demo", 1, 1, 0))
                .thenReturn(overBalls);

        Prediction exact = new Prediction("demo", 1, UUID.randomUUID(), 1, 0, Bucket.HIGH, Instant.now());
        Prediction adjacent = new Prediction("demo", 1, UUID.randomUUID(), 1, 0, Bucket.MID, Instant.now());
        Prediction miss = new Prediction("demo", 1, UUID.randomUUID(), 1, 0, Bucket.LOW, Instant.now());

        when(predictionRepository.findByMatchIdAndGameNumberAndInningsAndOverNumberAndPointsIsNull("demo", 1, 1, 0))
                .thenReturn(List.of(exact, adjacent, miss))
                .thenReturn(List.of());

        PredictionService.OverScoreResult first = service.scoreOver("demo", 1, 1, 0);
        assertEquals(12, first.actualRuns());
        assertEquals(Bucket.HIGH, first.actualBucket());
        assertEquals(3, first.scoredCount());
        assertEquals(10, exact.getPoints());
        assertEquals(3, adjacent.getPoints());
        assertEquals(0, miss.getPoints());

        // Second call is idempotent: no unscored rows left
        PredictionService.OverScoreResult second = service.scoreOver("demo", 1, 1, 0);
        assertEquals(0, second.scoredCount());
    }

    @Test
    void scoresPartialOverAtInningsEnd() {
        // Partial over with 2 legal balls totaling 4 runs (0-5)
        List<Ball> partialOver = List.of(
                ball(1, 1, 1, 1, 1, 4, 0, ExtraType.NONE, true, false),
                ball(2, 1, 1, 1, 2, 0, 0, ExtraType.NONE, true, true)
        );
        when(ballRepository.findByMatchIdAndGameNumberAndInningsAndOverNumberOrderBySeqAsc("demo", 1, 1, 1))
                .thenReturn(partialOver);

        Prediction pLow = new Prediction("demo", 1, UUID.randomUUID(), 1, 1, Bucket.LOW, Instant.now());
        Prediction pMid = new Prediction("demo", 1, UUID.randomUUID(), 1, 1, Bucket.MID, Instant.now());
        when(predictionRepository.findByMatchIdAndGameNumberAndInningsAndOverNumberAndPointsIsNull("demo", 1, 1, 1))
                .thenReturn(List.of(pLow, pMid));

        PredictionService.OverScoreResult result = service.scoreOver("demo", 1, 1, 1);
        assertEquals(4, result.actualRuns());
        assertEquals(Bucket.LOW, result.actualBucket());
        assertEquals(10, pLow.getPoints());
        assertEquals(3, pMid.getPoints());
    }

    @Test
    void gameNumberRolloverScopesPredictionsAndLeaderboardToCurrentGame() {
        UUID userA = UUID.randomUUID();
        UUID userB = UUID.randomUUID();
        Match game2 = liveMatch("demo", 2, 1, 20);
        when(matchRepository.findById("demo")).thenReturn(Optional.of(game2));
        when(matchRepository.findByIdForUpdate("demo")).thenReturn(Optional.of(game2));
        when(ballRepository.existsByMatchIdAndGameNumberAndInningsAndOverNumber("demo", 2, 1, 0))
                .thenReturn(false);
        when(ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 2, 1))
                .thenReturn(List.of());
        when(predictionRepository.saveAndFlush(any(Prediction.class))).thenAnswer(inv -> inv.getArgument(0));

        // New prediction in rolled-over game gets gameNumber = 2
        PredictionService.PredictionDto created = service.createPrediction(
                "demo", userA, new PredictionRequest(1, 0, "0-5"));
        assertEquals(2, created.gameNumber());

        PredictionRepository.LeaderboardRow rowA = mock(PredictionRepository.LeaderboardRow.class);
        when(rowA.getUserId()).thenReturn(userA);
        when(rowA.getName()).thenReturn("Alice");
        when(rowA.getPoints()).thenReturn(20L);
        when(rowA.getPredictions()).thenReturn(2L);
        when(rowA.getCorrect()).thenReturn(2L);

        PredictionRepository.LeaderboardRow rowB = mock(PredictionRepository.LeaderboardRow.class);
        when(rowB.getUserId()).thenReturn(userB);
        when(rowB.getName()).thenReturn("Bob");
        when(rowB.getPoints()).thenReturn(13L);
        when(rowB.getPredictions()).thenReturn(2L);
        when(rowB.getCorrect()).thenReturn(1L);

        when(predictionRepository.findLeaderboard("demo", 2)).thenReturn(List.of(rowA, rowB));

        List<PredictionService.LeaderboardEntry> leaderboard = service.getLeaderboard("demo");
        assertEquals(2, leaderboard.size());
        assertEquals(1, leaderboard.get(0).rank());
        assertEquals("Alice", leaderboard.get(0).name());
        assertEquals(20L, leaderboard.get(0).points());
        assertEquals(2, leaderboard.get(1).rank());
        assertEquals("Bob", leaderboard.get(1).name());

        verify(predictionRepository).findLeaderboard("demo", 2);
        verify(predictionRepository, never()).findLeaderboard("demo", 1);
    }
}
