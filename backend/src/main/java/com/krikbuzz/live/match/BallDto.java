package com.krikbuzz.live.match;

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
        Instant createdAt
) {
    public static BallDto from(Ball ball, ScoreboardService.Scoreboard scoreboard) {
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
                ball.getCreatedAt()
        );
    }
}
