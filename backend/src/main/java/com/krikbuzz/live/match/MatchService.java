package com.krikbuzz.live.match;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.common.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

@Service
public class MatchService {

    private static final int DEFAULT_PAGE_SIZE = 500;

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScoreboardService scoreboardService;
    private final ObjectMapper objectMapper;

    public MatchService(MatchRepository matchRepository,
                        BallRepository ballRepository,
                        ScoreboardService scoreboardService,
                        ObjectMapper objectMapper) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scoreboardService = scoreboardService;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public List<MatchDto> listMatches() {
        return matchRepository.findAll().stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public MatchDto getMatch(String matchId) {
        Match match = findMatchOrThrow(matchId);
        return toDto(match);
    }

    public List<BallDto> getBallsSince(String matchId, int since) {
        findMatchOrThrow(matchId);
        int pageSize = DEFAULT_PAGE_SIZE;
        int cursor = Math.max(since, 0);
        long serverTs = System.currentTimeMillis();
        List<BallDto> result = new ArrayList<>();
        while (true) {
            List<Ball> page = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                    matchId, cursor, PageRequest.of(0, pageSize));
            if (page.isEmpty()) {
                break;
            }
            for (Ball b : page) {
                result.add(BallDto.from(b, null, serverTs));
            }
            cursor = page.get(page.size() - 1).getSeq();
            if (page.size() < pageSize) {
                break;
            }
        }
        return result;
    }

    /**
     * Streams {"balls":[...]} directly to the output stream using keyset pagination so large
     * histories (e.g. 50,000+ balls) never load completely into heap memory or pin a DB connection.
     */
    public void streamBallsSince(String matchId, int since, int pageSize, OutputStream outputStream) throws IOException {
        int effectivePageSize = Math.max(1, pageSize);
        int cursor = Math.max(since, 0);
        long serverTs = System.currentTimeMillis();

        try (JsonGenerator gen = objectMapper.getFactory().createGenerator(outputStream, JsonEncoding.UTF8)) {
            gen.disable(JsonGenerator.Feature.AUTO_CLOSE_TARGET);
            gen.setCodec(objectMapper);
            gen.writeStartObject();
            gen.writeArrayFieldStart("balls");

            while (true) {
                List<Ball> page = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(
                        matchId, cursor, PageRequest.of(0, effectivePageSize));
                if (page.isEmpty()) {
                    break;
                }
                for (Ball b : page) {
                    objectMapper.writeValue(gen, BallDto.from(b, null, serverTs));
                }
                cursor = page.get(page.size() - 1).getSeq();
                if (page.size() < effectivePageSize) {
                    break;
                }
            }

            gen.writeEndArray();
            gen.writeEndObject();
            gen.flush();
        }
    }

    @Transactional(readOnly = true)
    public Match findMatchOrThrow(String matchId) {
        return matchRepository.findById(matchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                        "Match not found: " + matchId));
    }

    private MatchDto toDto(Match match) {
        List<Ball> currentInningsBalls = ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc(
                match.getId(), match.getGameNumber(), match.getCurrentInnings());
        ScoreboardService.Scoreboard scoreboard = scoreboardService.compute(currentInningsBalls);
        int lastSeq = ballRepository.findMaxSeqByMatchId(match.getId());
        return new MatchDto(
                match.getId(),
                match.getTitle(),
                match.getTeamA(),
                match.getTeamB(),
                match.getOversPerInnings(),
                match.getStatus(),
                match.getGameNumber(),
                match.getCurrentInnings(),
                match.getCurrentOver(),
                lastSeq,
                scoreboard
        );
    }

    public record MatchDto(
            String id,
            String title,
            String teamA,
            String teamB,
            int oversPerInnings,
            String status,
            int gameNumber,
            int currentInnings,
            int currentOver,
            int lastSeq,
            ScoreboardService.Scoreboard scoreboard
    ) {}
}
