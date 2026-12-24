package com.krikbuzz.live.simulator.service;

import com.krikbuzz.live.config.AppProperties;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.repository.MatchRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class BallRetentionServiceTest {

    private AppProperties propsWithRetention(int keepGames, int batchSize) {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/test", "u", "p", 5),
                new AppProperties.Security("12345678901234567890123456789012", 3600, "a@b.com", "pw"),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash"),
                new AppProperties.Simulator(false, 2000, 1500, 20,
                        new AppProperties.Simulator.DemoMatch("demo", "Demo", "A", "B")),
                new AppProperties.WebSocket(5000, 65536, 500, 500, 500, 25000L),
                new AppProperties.Commentary(4, 10000L, 64, 2),
                new AppProperties.Retention(keepGames, batchSize)
        );
    }

    @Test
    void defaultKeepAllDoesNotDeleteAnything() {
        BallRepository ballRepo = mock(BallRepository.class);
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRetentionService service = new BallRetentionService(ballRepo, matchRepo, propsWithRetention(0, 1000));

        assertEquals(0, service.pruneIfEnabled("demo", 10));
        verifyNoInteractions(ballRepo);
    }

    @Test
    void prunesOldGameNumbersInBatchesKeepingWindow() {
        BallRepository ballRepo = mock(BallRepository.class);
        MatchRepository matchRepo = mock(MatchRepository.class);
        // keepGames=2 at currentGameNumber=5 => keep games 4 and 5, delete game_number < 4.
        when(ballRepo.deleteOldGameBallsBatch("demo", 4, 250))
                .thenReturn(250)
                .thenReturn(250)
                .thenReturn(75);

        BallRetentionService service = new BallRetentionService(ballRepo, matchRepo, propsWithRetention(2, 250));
        int deleted = service.pruneIfEnabled("demo", 5);

        assertEquals(575, deleted);
        verify(ballRepo, times(3)).deleteOldGameBallsBatch("demo", 4, 250);
    }

    @Test
    void skipsPruningWhenNoGamesAreOlderThanWindow() {
        BallRepository ballRepo = mock(BallRepository.class);
        MatchRepository matchRepo = mock(MatchRepository.class);
        // keepGames=3 at currentGameNumber=3 => cutoff=1, nothing has game_number < 1.
        BallRetentionService service = new BallRetentionService(ballRepo, matchRepo, propsWithRetention(3, 1000));

        assertEquals(0, service.pruneIfEnabled("demo", 3));
        verifyNoInteractions(ballRepo);
    }
}
