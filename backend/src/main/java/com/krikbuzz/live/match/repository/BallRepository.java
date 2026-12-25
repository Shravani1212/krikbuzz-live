package com.krikbuzz.live.match.repository;

import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.entity.ExtraType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface BallRepository extends JpaRepository<Ball, Long> {

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int since);

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int since, Pageable pageable);

    @Modifying
    @Transactional
    @Query(value = """
            DELETE FROM balls
            WHERE id IN (
                SELECT id FROM balls
                WHERE match_id = :matchId AND game_number < :cutoffGameNumber
                ORDER BY id
                LIMIT :batchSize
            )
            """, nativeQuery = true)
    int deleteOldGameBallsBatch(
            @Param("matchId") String matchId,
            @Param("cutoffGameNumber") int cutoffGameNumber,
            @Param("batchSize") int batchSize);

    List<Ball> findByMatchIdAndGameNumberAndInningsOrderBySeqAsc(String matchId, int gameNumber, int innings);

    List<Ball> findByMatchIdAndGameNumberOrderBySeqAsc(String matchId, int gameNumber);

    List<Ball> findByMatchIdAndGameNumberAndInningsAndOverNumberOrderBySeqAsc(
            String matchId, int gameNumber, int innings, int overNumber);

    boolean existsByMatchIdAndGameNumberAndInningsAndOverNumber(
            String matchId, int gameNumber, int innings, int overNumber);

    @Query("SELECT COALESCE(MAX(b.seq), 0) FROM Ball b WHERE b.matchId = :matchId")
    int findMaxSeqByMatchId(@Param("matchId") String matchId);

    @Modifying
    @Transactional
    @Query("UPDATE Ball b SET b.commentary = :commentary WHERE b.matchId = :matchId AND b.seq = :seq")
    int updateCommentary(@Param("matchId") String matchId, @Param("seq") int seq, @Param("commentary") String commentary);

    @Query("""
            SELECT COUNT(b.id) AS ballCount,
                   COALESCE(SUM(b.runsBatter + b.extras), 0) AS totalRuns,
                   COALESCE(SUM(CASE WHEN b.wicket = true THEN 1 ELSE 0 END), 0) AS wickets,
                   COALESCE(SUM(CASE WHEN b.legal = true THEN 1 ELSE 0 END), 0) AS legalBalls,
                   COALESCE(SUM(CASE WHEN b.runsBatter = 4 THEN 1 ELSE 0 END), 0) AS fours,
                   COALESCE(SUM(CASE WHEN b.runsBatter = 6 THEN 1 ELSE 0 END), 0) AS sixes,
                   COALESCE(SUM(b.extras), 0) AS extras,
                   COALESCE(SUM(CASE WHEN b.extraType = com.krikbuzz.live.match.entity.ExtraType.WIDE THEN 1 ELSE 0 END), 0) AS wides,
                   COALESCE(SUM(CASE WHEN b.extraType = com.krikbuzz.live.match.entity.ExtraType.NO_BALL THEN 1 ELSE 0 END), 0) AS noBalls
            FROM Ball b
            WHERE b.matchId = :matchId
              AND b.gameNumber = :gameNumber
              AND b.innings = :innings
            """)
    InningsTotalsRow findInningsTotals(
            @Param("matchId") String matchId,
            @Param("gameNumber") int gameNumber,
            @Param("innings") int innings);

    @Query("""
            SELECT b.batter AS player,
                   COALESCE(SUM(b.runsBatter), 0) AS runs,
                   COALESCE(SUM(CASE WHEN b.extraType <> com.krikbuzz.live.match.entity.ExtraType.WIDE THEN 1 ELSE 0 END), 0) AS balls
            FROM Ball b
            WHERE b.matchId = :matchId
              AND b.gameNumber = :gameNumber
              AND b.innings = :innings
            GROUP BY b.batter
            ORDER BY COALESCE(SUM(b.runsBatter), 0) DESC, b.batter ASC
            """)
    List<BatterSummaryRow> findBatterSummaries(
            @Param("matchId") String matchId,
            @Param("gameNumber") int gameNumber,
            @Param("innings") int innings);

    @Query("""
            SELECT b.bowler AS player,
                   COALESCE(SUM(CASE WHEN b.wicket = true THEN 1 ELSE 0 END), 0) AS wickets,
                   COALESCE(SUM(b.runsBatter + b.extras), 0) AS runsConceded,
                   COALESCE(SUM(CASE WHEN b.legal = true THEN 1 ELSE 0 END), 0) AS legalBalls
            FROM Ball b
            WHERE b.matchId = :matchId
              AND b.gameNumber = :gameNumber
              AND b.innings = :innings
            GROUP BY b.bowler
            ORDER BY COALESCE(SUM(CASE WHEN b.wicket = true THEN 1 ELSE 0 END), 0) DESC,
                     COALESCE(SUM(b.runsBatter + b.extras), 0) ASC,
                     b.bowler ASC
            """)
    List<BowlerSummaryRow> findBowlerSummaries(
            @Param("matchId") String matchId,
            @Param("gameNumber") int gameNumber,
            @Param("innings") int innings);

    @Query("""
            SELECT b.overNumber AS overNumber,
                   COALESCE(SUM(b.runsBatter + b.extras), 0) AS runs
            FROM Ball b
            WHERE b.matchId = :matchId
              AND b.gameNumber = :gameNumber
              AND b.innings = :innings
            GROUP BY b.overNumber
            ORDER BY COALESCE(SUM(b.runsBatter + b.extras), 0) DESC, b.overNumber ASC
            """)
    List<OverSummaryRow> findOverSummaries(
            @Param("matchId") String matchId,
            @Param("gameNumber") int gameNumber,
            @Param("innings") int innings);

    interface InningsTotalsRow {
        Long getBallCount();
        Long getTotalRuns();
        Long getWickets();
        Long getLegalBalls();
        Long getFours();
        Long getSixes();
        Long getExtras();
        Long getWides();
        Long getNoBalls();
    }

    interface BatterSummaryRow {
        String getPlayer();
        Long getRuns();
        Long getBalls();
    }

    interface BowlerSummaryRow {
        String getPlayer();
        Long getWickets();
        Long getRunsConceded();
        Long getLegalBalls();
    }

    interface OverSummaryRow {
        Integer getOverNumber();
        Long getRuns();
    }
}
