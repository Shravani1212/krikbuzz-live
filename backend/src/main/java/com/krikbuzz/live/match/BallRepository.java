package com.krikbuzz.live.match;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface BallRepository extends JpaRepository<Ball, Long> {

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int since);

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
}
