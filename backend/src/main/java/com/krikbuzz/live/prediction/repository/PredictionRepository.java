package com.krikbuzz.live.prediction.repository;

import com.krikbuzz.live.prediction.entity.Prediction;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    List<Prediction> findByMatchIdAndGameNumberAndInningsAndOverNumberAndPointsIsNull(
            String matchId, int gameNumber, int innings, int overNumber);

    List<Prediction> findByMatchIdAndGameNumberAndUserIdOrderByInningsAscOverNumberAsc(
            String matchId, int gameNumber, UUID userId);

    @Query("""
            SELECT p.userId AS userId,
                   u.name AS name,
                   u.createdAt AS signupAt,
                   COALESCE(SUM(p.points), 0) AS points,
                   COUNT(p.id) AS predictions,
                   SUM(CASE WHEN p.points = 10 THEN 1 ELSE 0 END) AS correct
            FROM Prediction p
            JOIN User u ON u.id = p.userId
            WHERE p.matchId = :matchId
              AND p.gameNumber = :gameNumber
            GROUP BY p.userId, u.name, u.createdAt
            ORDER BY COALESCE(SUM(p.points), 0) DESC,
                     SUM(CASE WHEN p.points = 10 THEN 1 ELSE 0 END) DESC,
                     u.createdAt ASC,
                     p.userId ASC
            """)
    List<LeaderboardRow> findLeaderboard(
            @Param("matchId") String matchId,
            @Param("gameNumber") int gameNumber);

    interface LeaderboardRow {
        UUID getUserId();
        String getName();
        Instant getSignupAt();
        Long getPoints();
        Long getPredictions();
        Long getCorrect();
    }
}
