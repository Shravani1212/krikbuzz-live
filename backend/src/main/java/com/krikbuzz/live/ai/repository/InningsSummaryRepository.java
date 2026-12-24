package com.krikbuzz.live.ai.repository;

import com.krikbuzz.live.ai.entity.InningsSummary;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InningsSummaryRepository extends JpaRepository<InningsSummary, Long> {

    boolean existsByMatchIdAndGameNumberAndInnings(String matchId, int gameNumber, int innings);

    Optional<InningsSummary> findByMatchIdAndGameNumberAndInnings(String matchId, int gameNumber, int innings);

    List<InningsSummary> findByMatchIdOrderByGameNumberDescInningsDesc(String matchId);
}
