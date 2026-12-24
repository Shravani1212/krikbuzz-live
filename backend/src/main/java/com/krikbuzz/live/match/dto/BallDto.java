package com.krikbuzz.live.match.dto;

import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.service.ScoreboardService;

import java.time.Instant;

public record BallDto(
        String type,
        String matchId,
        int gameNumber,
        int seq,
        int innings,
        int over,
        int ballInOver,
        String batter,
        String bowler,
        int runsBatter,
        int extras,
        int totalRuns,
        String extraType,
        boolean legal,
        boolean wicket,
        String wicketType,
        String commentary,
        ScoreboardService.Scoreboard scoreboard,
        long createdTs,
        long serverTs,
        Instant createdAt
) {
    public static BallDto from(Ball ball, ScoreboardService.Scoreboard scoreboard) {
        long now = System.currentTimeMillis();
        return from(ball, scoreboard, now, now);
    }

    public static BallDto from(Ball ball, ScoreboardService.Scoreboard scoreboard, long serverTs) {
        long createdTs = ball.getCreatedAt() != null ? ball.getCreatedAt().toEpochMilli() : serverTs;
        return from(ball, scoreboard, createdTs, serverTs);
    }

    public static BallDto from(Ball ball, ScoreboardService.Scoreboard scoreboard, long createdTs, long serverTs) {
        return new BallDto(
                "ball",
                ball.getMatchId(),
                ball.getGameNumber(),
                ball.getSeq(),
                ball.getInnings(),
                ball.getOverNumber(),
                ball.getBallInOver(),
                ball.getBatter(),
                ball.getBowler(),
                ball.getRunsBatter(),
                ball.getExtras(),
                ball.totalRuns(),
                ball.getExtraType().name(),
                ball.isLegal(),
                ball.isWicket(),
                ball.getWicketType(),
                ball.getCommentary(),
                scoreboard,
                createdTs,
                serverTs,
                ball.getCreatedAt()
        );
    }

    public BallDto withServerTs(long newServerTs) {
        return new BallDto(
                type,
                matchId,
                gameNumber,
                seq,
                innings,
                over,
                ballInOver,
                batter,
                bowler,
                runsBatter,
                extras,
                totalRuns,
                extraType,
                legal,
                wicket,
                wicketType,
                commentary,
                scoreboard,
                createdTs,
                newServerTs,
                createdAt
        );
    }
}
