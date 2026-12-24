package com.krikbuzz.live.simulator.service;

import com.krikbuzz.live.match.controller.*;
import com.krikbuzz.live.match.dto.*;
import com.krikbuzz.live.match.entity.*;
import com.krikbuzz.live.match.repository.*;
import com.krikbuzz.live.match.service.*;

import com.krikbuzz.live.ai.service.CommentaryService;
import com.krikbuzz.live.ai.service.InningsSummaryService;
import com.krikbuzz.live.common.exception.ApiException;
import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.prediction.service.PredictionService;
import com.krikbuzz.live.ws.MatchHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class BallSimulator {

    private static final Logger log = LoggerFactory.getLogger(BallSimulator.class);
    private static final long WARN_THRESHOLD_MS = 200L;

    private static final String[] TEAM_A_BATTERS = {
            "Aarav Mehta", "Kabir Nair", "Rohan Deshmukh", "Vivaan Rao",
            "Devansh Kulkarni", "Ishaan Verma", "Siddharth Iyer", "Nikhil Kapoor",
            "Arjun Malhotra", "Karan Sethi", "Pranav Joshi"
    };
    private static final String[] TEAM_B_BATTERS = {
            "Liam Carter", "Ethan Brooks", "Noah Bennett", "Owen Mercer",
            "Lucas Hayes", "Mason Reid", "Caleb Foster", "Dylan Cole",
            "Nathan Price", "Grant Shaw", "Blake Turner"
    };
    private static final String[] TEAM_A_BOWLERS = {
            "Nikhil Kapoor", "Arjun Malhotra", "Karan Sethi", "Pranav Joshi", "Ishaan Verma"
    };
    private static final String[] TEAM_B_BOWLERS = {
            "Dylan Cole", "Nathan Price", "Grant Shaw", "Blake Turner", "Mason Reid"
    };
    private static final String[] WICKET_TYPES = {"caught", "bowled", "lbw", "run out"};

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScoreboardService scoreboardService;
    private final TransactionTemplate transactionTemplate;
    private final MatchHub matchHub;
    private final PredictionService predictionService;
    private final CommentaryService commentaryService;
    private final InningsSummaryService inningsSummaryService;
    private final BallRetentionService ballRetentionService;
    private final MatchSnapshotStore matchSnapshotStore;
    private final Executor scoringExecutor;
    private final AppProperties props;

    // In-memory seq counter per match, lazily initialized from max(seq) and guarded by per-match lock.
    private final ConcurrentHashMap<String, Integer> seqCounters = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReentrantLock> matchLocks = new ConcurrentHashMap<>();

    @Autowired
    public BallSimulator(MatchRepository matchRepository,
                         BallRepository ballRepository,
                         ScoreboardService scoreboardService,
                         TransactionTemplate transactionTemplate,
                         MatchHub matchHub,
                         PredictionService predictionService,
                         CommentaryService commentaryService,
                         InningsSummaryService inningsSummaryService,
                         BallRetentionService ballRetentionService,
                         MatchSnapshotStore matchSnapshotStore,
                         @Qualifier("scoringExecutor") Executor scoringExecutor,
                         AppProperties props) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scoreboardService = scoreboardService;
        this.transactionTemplate = transactionTemplate;
        this.matchHub = matchHub;
        this.predictionService = predictionService;
        this.commentaryService = commentaryService;
        this.inningsSummaryService = inningsSummaryService;
        this.ballRetentionService = ballRetentionService;
        this.matchSnapshotStore = matchSnapshotStore;
        this.scoringExecutor = scoringExecutor;
        this.props = props;
    }

    /**
     * Convenience constructor for synchronous unit tests.
     */
    public BallSimulator(MatchRepository matchRepository,
                         BallRepository ballRepository,
                         ScoreboardService scoreboardService,
                         TransactionTemplate transactionTemplate,
                         MatchHub matchHub,
                         PredictionService predictionService,
                         AppProperties props) {
        this(matchRepository, ballRepository, scoreboardService, transactionTemplate,
                matchHub, predictionService, null, null, null, null, Runnable::run, props);
    }

    /**
     * Loads the latest seq for a match at startup so the in-memory counter resumes strictly after persisted balls.
     */
    public void initCounterFromDb(String matchId) {
        ReentrantLock lock = matchLocks.computeIfAbsent(matchId, k -> new ReentrantLock());
        lock.lock();
        try {
            int maxSeq = ballRepository.findMaxSeqByMatchId(matchId);
            seqCounters.put(matchId, maxSeq);
            log.info("Initialized seq counter for match '{}' at {}", matchId, maxSeq);
        } finally {
            lock.unlock();
        }
    }

    public BallDto step(String matchId) {
        ReentrantLock lock = matchLocks.computeIfAbsent(matchId, k -> new ReentrantLock());
        long lockWaitStartNanos = System.nanoTime();
        lock.lock();
        long lockAcquiredNanos = System.nanoTime();
        long lockWaitMs = (lockAcquiredNanos - lockWaitStartNanos) / 1_000_000L;

        StepResult result;
        BallDto stampedDto = null;
        try {
            try {
                result = transactionTemplate.execute(status -> doStep(matchId));
            } catch (DataIntegrityViolationException ex) {
                // UNIQUE(match_id, seq) safety net: resync counter from DB and retry once in a fresh transaction.
                log.warn("Seq collision for match '{}'; resyncing counter from DB", matchId);
                seqCounters.put(matchId, ballRepository.findMaxSeqByMatchId(matchId));
                result = transactionTemplate.execute(status -> doStep(matchId));
            }
            long committedNanos = System.nanoTime();
            long stepMs = (committedNanos - lockWaitStartNanos) / 1_000_000L;

            if (result != null) {
                // Stamp serverTs at the exact moment we hand the committed ball to broadcast.
                long serverTs = System.currentTimeMillis();
                stampedDto = result.dto().withServerTs(serverTs);

                // Update in-memory match snapshot & pre-serialized JSON immediately after commit (no SQL).
                if (matchSnapshotStore != null && result.matchSnapshot() != null) {
                    matchSnapshotStore.updateAfterBall(
                            result.matchSnapshot(),
                            stampedDto.scoreboard(),
                            stampedDto.seq(),
                            result.currentBatters(),
                            stampedDto.bowler()
                    );
                }

                long broadcastStartTs = System.currentTimeMillis();
                long serverTsToBroadcastMs = Math.max(0L, broadcastStartTs - stampedDto.serverTs());
                long createdToBroadcastMs = Math.max(0L, broadcastStartTs - stampedDto.createdTs());

                // 1. Broadcast the ball FIRST (async per session, never throws).
                MatchHub.BroadcastMetrics metrics = matchHub.broadcastBall(matchId, stampedDto);
                long broadcastMs = metrics != null ? metrics.broadcastMs() : 0L;
                int clients = metrics != null ? metrics.clients() : 0;

                boolean slow = lockWaitMs > WARN_THRESHOLD_MS
                        || stepMs > WARN_THRESHOLD_MS
                        || serverTsToBroadcastMs > WARN_THRESHOLD_MS
                        || broadcastMs > WARN_THRESHOLD_MS;
                String msg = "ball match={} seq={} over={}.{} clients={} lockWaitMs={} stepMs={} createdToBroadcastMs={} serverTsToBroadcastMs={} broadcastMs={}";
                if (slow) {
                    log.warn(msg, matchId, stampedDto.seq(), stampedDto.over(), stampedDto.ballInOver(),
                            clients, lockWaitMs, stepMs, createdToBroadcastMs, serverTsToBroadcastMs, broadcastMs);
                } else {
                    log.info(msg, matchId, stampedDto.seq(), stampedDto.over(), stampedDto.ballInOver(),
                            clients, lockWaitMs, stepMs, createdToBroadcastMs, serverTsToBroadcastMs, broadcastMs);
                }
            }
        } finally {
            lock.unlock();
        }

        // 2. Enqueue commentary strictly AFTER commit, broadcast, and lock release (never blocks the feed).
        if (stampedDto != null && commentaryService != null) {
            try {
                commentaryService.enqueue(matchId, stampedDto);
            } catch (Exception ex) {
                log.warn("Commentary enqueue failed for seq={}: {}", stampedDto.seq(), ex.getMessage());
            }
        }

        // 3. Dispatch scoring OFF the match lock and OFF the broadcast path so it never delays the next ball.
        if (result != null && result.overCompleted() && stampedDto != null) {
            final int gameNumber = stampedDto.gameNumber();
            final int innings = stampedDto.innings();
            final int over = stampedDto.over();
            final int seq = stampedDto.seq();
            try {
                scoringExecutor.execute(() -> {
                    try {
                        predictionService.scoreOverAndBroadcast(matchId, gameNumber, innings, over);
                    } catch (Exception ex) {
                        log.error("Prediction scoring failed after ball seq={} for match {}: {}",
                                seq, matchId, ex.getMessage());
                    }
                });
            } catch (Exception ex) {
                log.error("Failed to enqueue scoring after ball seq={} for match {}: {}",
                        seq, matchId, ex.getMessage());
            }
        }
        // 4. Generate AI innings summary asynchronously when an innings ends (never blocks the ball feed).
        if (result != null && result.inningsEnded() && stampedDto != null && inningsSummaryService != null) {
            try {
                inningsSummaryService.enqueue(matchId, stampedDto.gameNumber(), stampedDto.innings());
            } catch (Exception ex) {
                log.warn("Innings summary enqueue failed for match={} game={} innings={}: {}",
                        matchId, stampedDto.gameNumber(), stampedDto.innings(), ex.getMessage());
            }
        }
        // 5. Optional retention pruning of old game_numbers off-path after rollover (disabled by default).
        if (result != null && result.rolledOver() && stampedDto != null && ballRetentionService != null) {
            final int newGameNumber = stampedDto.gameNumber();
            try {
                scoringExecutor.execute(() -> {
                    try {
                        ballRetentionService.pruneIfEnabled(matchId, newGameNumber);
                    } catch (Exception ex) {
                        log.warn("Ball retention pruning failed for match={} game={}: {}",
                                matchId, newGameNumber, ex.getMessage());
                    }
                });
            } catch (Exception ex) {
                log.warn("Failed to enqueue retention pruning for match={} game={}: {}",
                        matchId, newGameNumber, ex.getMessage());
            }
        }
        return stampedDto;
    }

    private StepResult doStep(String matchId) {
        long createdTs = System.currentTimeMillis();

        // Pessimistic write lock serializes delivery inserts against prediction lock checks.
        Match match = matchRepository.findByIdForUpdate(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                        "Match not found: " + matchId));

        int gameNumber = match.getGameNumber();
        int innings = match.getCurrentInnings();
        int oversLimit = match.getOversPerInnings();

        List<Ball> inningsBalls = ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc(
                matchId, gameNumber, innings);
        ScoreboardService.Scoreboard current = scoreboardService.compute(inningsBalls);

        // If innings already ended, advance innings or roll demo game_number without resetting seq.
        boolean rolledOver = false;
        if (current.legalBalls() >= oversLimit * 6 || current.wickets() >= 10) {
            if (innings == 1) {
                innings = 2;
                match.setCurrentInnings(2);
                match.setCurrentOver(0);
                inningsBalls = List.of();
                current = scoreboardService.compute(inningsBalls);
            } else if (props.simulator().demoMatch().id().equals(matchId)) {
                gameNumber = match.getGameNumber() + 1;
                innings = 1;
                match.setGameNumber(gameNumber);
                match.setCurrentInnings(1);
                match.setCurrentOver(0);
                match.setStatus("LIVE");
                inningsBalls = List.of();
                current = scoreboardService.compute(inningsBalls);
                rolledOver = true;
                log.info("Demo match rolled over to game_number={}", gameNumber);
            } else {
                match.setStatus("COMPLETED");
                matchRepository.save(match);
                throw new ApiException(HttpStatus.CONFLICT, "MATCH_COMPLETED", "Match is already completed");
            }
        }

        int currentSeq = seqCounters.computeIfAbsent(matchId, ballRepository::findMaxSeqByMatchId);
        int nextSeq = currentSeq + 1;

        int overNumber = current.legalBalls() / 6;
        int ballInOverBefore = current.legalBalls() % 6;

        Delivery delivery = generateDelivery();
        int ballInOver = delivery.legal() ? ballInOverBefore + 1 : ballInOverBefore;

        String[] batters = innings == 1 ? TEAM_A_BATTERS : TEAM_B_BATTERS;
        String[] bowlers = innings == 1 ? TEAM_B_BOWLERS : TEAM_A_BOWLERS;
        int wicketsSoFar = current.wickets();
        int batterIdx = Math.min(wicketsSoFar + (ballInOverBefore % 2), batters.length - 1);
        String batter = batters[batterIdx];
        String bowler = bowlers[overNumber % bowlers.length];

        Ball ball = new Ball(
                matchId,
                gameNumber,
                nextSeq,
                innings,
                overNumber,
                ballInOver,
                batter,
                bowler,
                delivery.runsBatter(),
                delivery.extras(),
                delivery.extraType(),
                delivery.legal(),
                delivery.wicket(),
                delivery.wicketType(),
                null,
                Instant.ofEpochMilli(createdTs)
        );
        ballRepository.saveAndFlush(ball);
        seqCounters.put(matchId, nextSeq);

        int newLegalBalls = current.legalBalls() + (delivery.legal() ? 1 : 0);
        int newWickets = current.wickets() + (delivery.wicket() ? 1 : 0);
        int newRuns = current.runs() + ball.totalRuns();
        int newWides = current.wides() + (delivery.extraType() == ExtraType.WIDE ? 1 : 0);
        int newNoBalls = current.noBalls() + (delivery.extraType() == ExtraType.NO_BALL ? 1 : 0);

        match.setCurrentOver(newLegalBalls / 6);
        match.setCurrentInnings(innings);
        match.setGameNumber(gameNumber);
        matchRepository.save(match);

        ScoreboardService.Scoreboard updated = new ScoreboardService.Scoreboard(
                newRuns,
                newWickets,
                newLegalBalls,
                scoreboardService.formatOvers(newLegalBalls),
                scoreboardService.computeRunRate(newRuns, newLegalBalls),
                newWides,
                newNoBalls
        );
        int nonStrikerIdx = Math.min(newWickets + ((ballInOverBefore + 1) % 2), batters.length - 1);
        List<String> currentBatters = batters[batterIdx].equals(batters[nonStrikerIdx])
                ? List.of(batter)
                : List.of(batter, batters[nonStrikerIdx]);
        boolean sixLegalComplete = delivery.legal() && ballInOver == 6;
        boolean inningsEnded = newWickets >= 10 || newLegalBalls >= oversLimit * 6;
        return new StepResult(
                BallDto.from(ball, updated, createdTs, createdTs),
                sixLegalComplete || inningsEnded,
                inningsEnded,
                rolledOver,
                match,
                currentBatters
        );
    }

    private record StepResult(
            BallDto dto,
            boolean overCompleted,
            boolean inningsEnded,
            boolean rolledOver,
            Match matchSnapshot,
            List<String> currentBatters
    ) {}

    private Delivery generateDelivery() {
        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < 30) {
            return new Delivery(0, 0, ExtraType.NONE, true, false, null);
        } else if (roll < 58) {
            return new Delivery(1, 0, ExtraType.NONE, true, false, null);
        } else if (roll < 68) {
            return new Delivery(2, 0, ExtraType.NONE, true, false, null);
        } else if (roll < 70) {
            return new Delivery(3, 0, ExtraType.NONE, true, false, null);
        } else if (roll < 82) {
            return new Delivery(4, 0, ExtraType.NONE, true, false, null);
        } else if (roll < 89) {
            return new Delivery(6, 0, ExtraType.NONE, true, false, null);
        } else if (roll < 93) {
            return new Delivery(0, 1, ExtraType.WIDE, false, false, null);
        } else if (roll < 95) {
            int batRuns = ThreadLocalRandom.current().nextBoolean() ? 1 : 0;
            return new Delivery(batRuns, 1, ExtraType.NO_BALL, false, false, null);
        } else {
            String type = WICKET_TYPES[ThreadLocalRandom.current().nextInt(WICKET_TYPES.length)];
            return new Delivery(0, 0, ExtraType.NONE, true, true, type);
        }
    }

    private record Delivery(int runsBatter, int extras, ExtraType extraType,
                            boolean legal, boolean wicket, String wicketType) {}
}
