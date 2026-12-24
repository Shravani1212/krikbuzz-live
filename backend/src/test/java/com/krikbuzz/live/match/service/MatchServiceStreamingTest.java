package com.krikbuzz.live.match.service;

import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.entity.ExtraType;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.repository.MatchRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MatchServiceStreamingTest {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    private Ball ball(int seq) {
        return new Ball("demo", 1, seq, 1, (seq - 1) / 6, ((seq - 1) % 6) + 1,
                "Aarav Mehta", "Dylan Cole", 1, 0, ExtraType.NONE, true, false, null,
                "Single to mid-on.", Instant.parse("2026-12-22T12:00:00Z"));
    }

    @Test
    void streamsBallsUsingKeysetPaginationPreservingContract() throws Exception {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchService service = new MatchService(matchRepo, ballRepo, new ScoreboardService(), objectMapper);

        when(ballRepo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), argThat(p -> p.getPageSize() == 2)))
                .thenReturn(List.of(ball(1), ball(2)));
        when(ballRepo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(2), argThat(p -> p.getPageSize() == 2)))
                .thenReturn(List.of(ball(3), ball(4)));
        when(ballRepo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(4), argThat(p -> p.getPageSize() == 2)))
                .thenReturn(List.of(ball(5)));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.streamBallsSince("demo", 0, 2, out);

        JsonNode root = objectMapper.readTree(out.toString(StandardCharsets.UTF_8));
        JsonNode arr = root.get("balls");
        assertEquals(5, arr.size());
        for (int i = 0; i < 5; i++) {
            assertEquals("ball", arr.get(i).get("type").asText());
            assertEquals(i + 1, arr.get(i).get("seq").asInt());
            assertEquals("Aarav Mehta", arr.get(i).get("batter").asText());
        }
        verify(ballRepo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(0), argThat((Pageable p) -> p.getPageSize() == 2));
        verify(ballRepo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(2), argThat((Pageable p) -> p.getPageSize() == 2));
        verify(ballRepo).findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(4), argThat((Pageable p) -> p.getPageSize() == 2));
        verifyNoMoreInteractions(ballRepo);
    }

    @Test
    void streamsEmptyArrayWhenNoBallsMatch() throws Exception {
        MatchRepository matchRepo = mock(MatchRepository.class);
        BallRepository ballRepo = mock(BallRepository.class);
        MatchService service = new MatchService(matchRepo, ballRepo, new ScoreboardService(), objectMapper);

        when(ballRepo.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(eq("demo"), eq(50), argThat(p -> p.getPageSize() == 500)))
                .thenReturn(List.of());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        service.streamBallsSince("demo", 50, 500, out);

        assertEquals("{\"balls\":[]}", out.toString(StandardCharsets.UTF_8));
    }
}
