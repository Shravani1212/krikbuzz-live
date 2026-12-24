package com.krikbuzz.live.match.service;

import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.entity.ExtraType;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class ScoreboardService {

    public Scoreboard compute(List<Ball> balls) {
        int runs = 0;
        int wickets = 0;
        int legalBalls = 0;
        int wides = 0;
        int noBalls = 0;

        for (Ball ball : balls) {
            runs += ball.getRunsBatter() + ball.getExtras();
            if (ball.isWicket()) {
                wickets++;
            }
            if (ball.isLegal()) {
                legalBalls++;
            }
            if (ball.getExtraType() == ExtraType.WIDE) {
                wides++;
            } else if (ball.getExtraType() == ExtraType.NO_BALL) {
                noBalls++;
            }
        }

        String overs = formatOvers(legalBalls);
        double runRate = computeRunRate(runs, legalBalls);
        return new Scoreboard(runs, wickets, legalBalls, overs, runRate, wides, noBalls);
    }

    public String formatOvers(int legalBalls) {
        if (legalBalls < 0) {
            throw new IllegalArgumentException("legalBalls cannot be negative");
        }
        int completedOvers = legalBalls / 6;
        int ballsInCurrentOver = legalBalls % 6;
        return completedOvers + "." + ballsInCurrentOver;
    }

    public double computeRunRate(int runs, int legalBalls) {
        if (legalBalls <= 0) {
            return 0.0;
        }
        BigDecimal rate = BigDecimal.valueOf(runs)
                .multiply(BigDecimal.valueOf(6))
                .divide(BigDecimal.valueOf(legalBalls), 2, RoundingMode.HALF_UP);
        return rate.doubleValue();
    }

    public record Scoreboard(
            int runs,
            int wickets,
            int legalBalls,
            String overs,
            double runRate,
            int wides,
            int noBalls
    ) {}
}
