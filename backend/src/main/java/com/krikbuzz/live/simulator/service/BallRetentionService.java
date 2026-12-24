package com.krikbuzz.live.simulator.service;

import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.entity.Match;
import com.krikbuzz.live.match.repository.MatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Optional retention pruning for balls belonging to old completed game_numbers.
 * Disabled by default (app.retention.keep-games=0).
 */
@Service
public class BallRetentionService {

    private static final Logger log = LoggerFactory.getLogger(BallRetentionService.class);
    private static final int MAX_BATCHES_PER_RUN = 1000;

    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;
    private final AppProperties props;

    public BallRetentionService(BallRepository ballRepository,
                                MatchRepository matchRepository,
                                AppProperties props) {
        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
        this.props = props;
    }

    /**
     * Prunes balls from game_numbers older than the configured retention window for the given match.
     *
     * @return total number of deleted ball rows
     */
    public int pruneIfEnabled(String matchId, int currentGameNumber) {
        AppProperties.Retention retention = props.retention();
        if (retention == null || retention.keepGames() <= 0) {
            return 0;
        }
        int keepGames = retention.keepGames();
        int batchSize = Math.max(1, retention.pruneBatchSize());
        // keepGames=1 keeps only currentGameNumber; cutoff = currentGameNumber - keepGames + 1.
        int cutoffGameNumber = currentGameNumber - keepGames + 1;
        if (cutoffGameNumber <= 1) {
            return 0;
        }

        int totalDeleted = 0;
        for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
            int deleted = ballRepository.deleteOldGameBallsBatch(matchId, cutoffGameNumber, batchSize);
            totalDeleted += deleted;
            if (deleted < batchSize) {
                break;
            }
        }
        if (totalDeleted > 0) {
            log.info("Pruned {} ball(s) for match={} (game_number < {}, keepGames={})",
                    totalDeleted, matchId, cutoffGameNumber, keepGames);
        }
        return totalDeleted;
    }

    /**
     * Convenience wrapper that looks up the match's current game_number before pruning.
     */
    public int pruneMatchIfEnabled(String matchId) {
        AppProperties.Retention retention = props.retention();
        if (retention == null || retention.keepGames() <= 0) {
            return 0;
        }
        return matchRepository.findById(matchId)
                .map(Match::getGameNumber)
                .map(gameNumber -> pruneIfEnabled(matchId, gameNumber))
                .orElse(0);
    }
}
