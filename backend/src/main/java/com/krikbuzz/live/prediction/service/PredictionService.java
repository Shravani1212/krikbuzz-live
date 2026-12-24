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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class PredictionService {

    private static final Logger log = LoggerFactory.getLogger(PredictionService.class);

    private final PredictionRepository predictionRepository;
    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScoreboardService scoreboardService;
    private final TransactionTemplate transactionTemplate;
    private final MatchHub matchHub;
    private final ObjectMapper objectMapper;

    public PredictionService(PredictionRepository predictionRepository,
                             MatchRepository matchRepository,
                             BallRepository ballRepository,
                             ScoreboardService scoreboardService,
                             TransactionTemplate transactionTemplate,
                             MatchHub matchHub,
                             ObjectMapper objectMapper) {
        this.predictionRepository = predictionRepository;
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scoreboardService = scoreboardService;
        this.transactionTemplate = transactionTemplate;
        this.matchHub = matchHub;
        this.objectMapper = objectMapper;
    }

    public PredictionDto createPrediction(String matchId, UUID userId, PredictionRequest request) {
        Bucket bucket = Bucket.fromLabel(request.bucket());
        if (bucket == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BUCKET",
                    "bucket must be one of: 0-5, 6-10, 11+");
        }
        int innings = request.innings();
        if (innings != 1 && innings != 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INNINGS",
                    "innings must be 1 or 2");
        }
        int over = request.over();

        try {
            return transactionTemplate.execute(status -> {
                // Lock the match row so ball insertion and lock check serialize cleanly.
                Match match = matchRepository.findByIdForUpdate(matchId)
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                                "Match not found: " + matchId));

                if (over < 0 || over >= match.getOversPerInnings()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OVER",
                            "over must be between 0 and " + (match.getOversPerInnings() - 1));
                }

                int gameNumber = match.getGameNumber();
                assertOverUnlocked(match, gameNumber, innings, over);

                Prediction prediction = new Prediction(
                        matchId,
                        gameNumber,
                        userId,
                        innings,
                        over,
                        bucket,
                        Instant.now()
                );
                Prediction saved = predictionRepository.saveAndFlush(prediction);
                return PredictionDto.from(saved);
            });
        } catch (DataIntegrityViolationException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PREDICTED",
                    "You have already submitted a prediction for this over");
        }
    }

    private void assertOverUnlocked(Match match, int gameNumber, int innings, int over) {
        if ("COMPLETED".equalsIgnoreCase(match.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "OVER_LOCKED", "Match is already completed");
        }
        if (innings < match.getCurrentInnings()) {
            throw new ApiException(HttpStatus.CONFLICT, "OVER_LOCKED", "Innings has already finished");
        }
        // Any delivery (including wides/no-balls) locks the over immediately.
        if (ballRepository.existsByMatchIdAndGameNumberAndInningsAndOverNumber(
                match.getId(), gameNumber, innings, over)) {
            throw new ApiException(HttpStatus.CONFLICT, "OVER_LOCKED", "Over has already started");
        }
        if (innings == match.getCurrentInnings()) {
            List<Ball> inningsBalls = ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc(
                    match.getId(), gameNumber, innings);
            ScoreboardService.Scoreboard sb = scoreboardService.compute(inningsBalls);
            if (sb.wickets() >= 10 || sb.legalBalls() >= match.getOversPerInnings() * 6) {
                throw new ApiException(HttpStatus.CONFLICT, "OVER_LOCKED", "Innings has already finished");
            }
        }
    }

    /**
     * Idempotent scoring: only scores predictions where points IS NULL.
     */
    public OverScoreResult scoreOver(String matchId, int gameNumber, int innings, int overNumber) {
        return transactionTemplate.execute(status -> {
            List<Ball> overBalls = ballRepository
                    .findByMatchIdAndGameNumberAndInningsAndOverNumberOrderBySeqAsc(
                            matchId, gameNumber, innings, overNumber);
            int actualRuns = 0;
            for (Ball ball : overBalls) {
                actualRuns += ball.totalRuns();
            }
            Bucket actualBucket = Bucket.fromRuns(actualRuns);

            List<Prediction> unscored = predictionRepository
                    .findByMatchIdAndGameNumberAndInningsAndOverNumberAndPointsIsNull(
                            matchId, gameNumber, innings, overNumber);
            for (Prediction prediction : unscored) {
                prediction.setPoints(prediction.getBucket().scoreAgainst(actualBucket));
            }
            if (!unscored.isEmpty()) {
                predictionRepository.saveAll(unscored);
            }
            return new OverScoreResult(
                    matchId, gameNumber, innings, overNumber, actualRuns, actualBucket, unscored.size());
        });
    }

    /**
     * Scores an over and broadcasts the updated leaderboard. Never throws into the simulator.
     */
    public void scoreOverAndBroadcast(String matchId, int gameNumber, int innings, int overNumber) {
        try {
            OverScoreResult scored = scoreOver(matchId, gameNumber, innings, overNumber);
            if (scored == null) {
                return;
            }
            List<LeaderboardEntry> entries = buildLeaderboard(matchId, gameNumber);
            LeaderboardMessage message = new LeaderboardMessage(
                    "leaderboard",
                    matchId,
                    gameNumber,
                    innings,
                    overNumber,
                    scored.actualRuns(),
                    scored.actualBucket().getLabel(),
                    entries
            );
            String json = objectMapper.writeValueAsString(message);
            matchHub.broadcast(matchId, json);
        } catch (Exception ex) {
            log.error("Failed to score/broadcast leaderboard for match={} game={} innings={} over={}: {}",
                    matchId, gameNumber, innings, overNumber, ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<LeaderboardEntry> getLeaderboard(String matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                        "Match not found: " + matchId));
        return buildLeaderboard(matchId, match.getGameNumber());
    }

    @Transactional(readOnly = true)
    public List<PredictionDto> getMyPredictions(String matchId, UUID userId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                        "Match not found: " + matchId));
        return predictionRepository
                .findByMatchIdAndGameNumberAndUserIdOrderByInningsAscOverNumberAsc(
                        matchId, match.getGameNumber(), userId)
                .stream()
                .map(PredictionDto::from)
                .toList();
    }

    private List<LeaderboardEntry> buildLeaderboard(String matchId, int gameNumber) {
        List<PredictionRepository.LeaderboardRow> rows = predictionRepository.findLeaderboard(matchId, gameNumber);
        List<LeaderboardEntry> entries = new ArrayList<>(rows.size());
        int rank = 1;
        for (PredictionRepository.LeaderboardRow row : rows) {
            entries.add(new LeaderboardEntry(
                    rank++,
                    row.getUserId(),
                    row.getName(),
                    row.getPoints() == null ? 0L : row.getPoints(),
                    row.getPredictions() == null ? 0L : row.getPredictions(),
                    row.getCorrect() == null ? 0L : row.getCorrect()
            ));
        }
        return entries;
    }

    public record PredictionDto(
            Long id,
            String matchId,
            int gameNumber,
            int innings,
            int over,
            String bucket,
            Integer points,
            String outcome,
            Instant createdAt
    ) {
        public static PredictionDto from(Prediction p) {
            String outcome;
            if (p.getPoints() == null) {
                outcome = "PENDING";
            } else if (p.getPoints() == 10) {
                outcome = "EXACT";
            } else if (p.getPoints() == 3) {
                outcome = "ADJACENT";
            } else {
                outcome = "MISS";
            }
            return new PredictionDto(
                    p.getId(),
                    p.getMatchId(),
                    p.getGameNumber(),
                    p.getInnings(),
                    p.getOverNumber(),
                    p.getBucket().getLabel(),
                    p.getPoints(),
                    outcome,
                    p.getCreatedAt()
            );
        }
    }

    public record LeaderboardEntry(
            int rank,
            UUID userId,
            String name,
            long points,
            long predictions,
            long correct
    ) {}

    public record LeaderboardMessage(
            String type,
            String matchId,
            int gameNumber,
            int innings,
            int over,
            int actualRuns,
            String actualBucket,
            List<LeaderboardEntry> leaderboard
    ) {}

    public record OverScoreResult(
            String matchId,
            int gameNumber,
            int innings,
            int over,
            int actualRuns,
            Bucket actualBucket,
            int scoredCount
    ) {}
}
