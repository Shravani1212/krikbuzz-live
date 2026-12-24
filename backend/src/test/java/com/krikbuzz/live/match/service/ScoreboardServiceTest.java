package com.krikbuzz.live.match.service;

import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.entity.ExtraType;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScoreboardServiceTest {

    private final ScoreboardService service = new ScoreboardService();

    private Ball ball(int seq, int runsBatter, int extras, ExtraType extraType, boolean legal, boolean wicket) {
        return new Ball("demo", 1, seq, 1, 0, seq, "Kohli", "Starc",
                runsBatter, extras, extraType, legal, wicket, wicket ? "caught" : null, null, Instant.now());
    }

    @Test
    void emptyBallsReturnsZeroesWithoutDivideByZero() {
        ScoreboardService.Scoreboard sb = service.compute(List.of());
        assertEquals(0, sb.runs());
        assertEquals(0, sb.wickets());
        assertEquals(0, sb.legalBalls());
        assertEquals("0.0", sb.overs());
        assertEquals(0.0, sb.runRate());
        assertEquals(0, sb.wides());
        assertEquals(0, sb.noBalls());
    }

    @Test
    void widesAndNoBallsAddRunsButDoNotCountAsLegalBalls() {
        List<Ball> balls = List.of(
                ball(1, 0, 1, ExtraType.WIDE, false, false),
                ball(2, 4, 1, ExtraType.NO_BALL, false, false),
                ball(3, 1, 0, ExtraType.NONE, true, false)
        );
        ScoreboardService.Scoreboard sb = service.compute(balls);
        assertEquals(7, sb.runs());
        assertEquals(0, sb.wickets());
        assertEquals(1, sb.legalBalls());
        assertEquals("0.1", sb.overs());
        assertEquals(42.0, sb.runRate());
        assertEquals(1, sb.wides());
        assertEquals(1, sb.noBalls());
    }

    @Test
    void onlyIllegalBallsKeepRunRateAtZeroAndOversAtZero() {
        List<Ball> balls = List.of(
                ball(1, 0, 1, ExtraType.WIDE, false, false),
                ball(2, 0, 1, ExtraType.NO_BALL, false, false)
        );
        ScoreboardService.Scoreboard sb = service.compute(balls);
        assertEquals(2, sb.runs());
        assertEquals(0, sb.legalBalls());
        assertEquals("0.0", sb.overs());
        assertEquals(0.0, sb.runRate());
    }

    @Test
    void formatsOversAsDotNotationForSeventyFiveLegalBalls() {
        assertEquals("12.3", service.formatOvers(75));
        assertEquals("2.0", service.formatOvers(12));
        assertEquals("0.5", service.formatOvers(5));
    }

    @Test
    void computesRunsWicketsOversAndRunRateAcrossMixedDeliveries() {
        List<Ball> balls = List.of(
                ball(1, 4, 0, ExtraType.NONE, true, false),
                ball(2, 0, 0, ExtraType.NONE, true, true),
                ball(3, 0, 1, ExtraType.WIDE, false, false),
                ball(4, 6, 0, ExtraType.NONE, true, false),
                ball(5, 1, 0, ExtraType.NONE, true, false),
                ball(6, 2, 0, ExtraType.NONE, true, false),
                ball(7, 0, 0, ExtraType.NONE, true, true),
                ball(8, 1, 0, ExtraType.NONE, true, false)
        );
        ScoreboardService.Scoreboard sb = service.compute(balls);
        assertEquals(15, sb.runs());
        assertEquals(2, sb.wickets());
        assertEquals(7, sb.legalBalls());
        assertEquals("1.1", sb.overs());
        assertEquals(12.86, sb.runRate());
        assertEquals(1, sb.wides());
        assertEquals(0, sb.noBalls());
    }

    @Test
    void rejectsNegativeLegalBalls() {
        assertThrows(IllegalArgumentException.class, () -> service.formatOvers(-1));
    }
}
