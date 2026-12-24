package com.krikbuzz.live.match.service;

import com.krikbuzz.live.match.dto.BallDto;
import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.entity.Match;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.repository.MatchRepository;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.common.exception.ApiException;
import com.krikbuzz.live.config.ReplayConnectionGuard;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final MatchSnapshotStore snapshotStore;
    private final ReplayConnectionGuard replayGuard;

    @Autowired
    public MatchService(MatchRepository matchRepository,
                        BallRepository ballRepository,
                        ScoreboardService scoreboardService,
                        ObjectMapper objectMapper,
                        MatchSnapshotStore snapshotStore,
                        ReplayConnectionGuard replayGuard) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scoreboardService = scoreboardService;
        this.objectMapper = objectMapper;
        this.snapshotStore = snapshotStore;
        this.replayGuard = replayGuard;
    }

    /**
     * Convenience constructor for focused unit tests.
     */
    public MatchService(MatchRepository matchRepository,
                        BallRepository ballRepository,
                        ScoreboardService scoreboardService,
                        ObjectMapper objectMapper) {
        this(matchRepository, ballRepository, scoreboardService, objectMapper, null, null);
    }

    public List<MatchDto> listMatches() {
        if (snapshotStore != null) {
            return snapshotStore.listMatchDtos();
        }
        return matchRepository.findAll().stream()
                .map(this::toDto)
                .toList();
    }

    public MatchDto getMatch(String matchId) {
        if (snapshotStore != null) {
            return snapshotStore.getSnapshot(matchId)
                    .map(MatchSnapshotStore.MatchSnapshot::toDto)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                            "Match not found: " + matchId));
        }
        Match match = findMatchOrThrow(matchId);
        return toDto(match);
    }

    public MatchSnapshotStore.CachedResponse getListCachedResponse() {
        if (snapshotStore != null) {
            return snapshotStore.getListResponse();
        }
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(java.util.Map.of("matches", listMatches()));
            return new MatchSnapshotStore.CachedResponse(bytes, "\"" + Integer.toHexString(java.util.Arrays.hashCode(bytes)) + "\"");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize matches response", ex);
        }
    }

    public MatchSnapshotStore.CachedResponse getMatchCachedResponse(String matchId) {
        if (snapshotStore != null) {
            return snapshotStore.getMatchResponse(matchId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND",
                            "Match not found: " + matchId));
        }
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(getMatch(matchId));
            return new MatchSnapshotStore.CachedResponse(bytes, "\"" + Integer.toHexString(java.util.Arrays.hashCode(bytes)) + "\"");
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize match response", ex);
        }
    }

    public boolean matchExistsFast(String matchId) {
        if (snapshotStore != null && snapshotStore.exists(matchId)) {
            return true;
        }
        findMatchOrThrow(matchId);
        return true;
    }

    public List<BallDto> getBallsSince(String matchId, int since) {
        matchExistsFast(matchId);
        boolean acquired = false;
        if (replayGuard != null) {
            acquired = replayGuard.tryAcquire("http-balls:" + matchId);
            if (!acquired) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REPLAY_BUSY",
                        "Replay capacity temporarily busy; please retry.", 1);
            }
        }
        try {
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
        } finally {
            if (acquired) {
                replayGuard.release();
            }
        }
    }

    /**
     * Streams {"balls":[...]} directly to the output stream using keyset pagination so large
     * histories (e.g. 50,000+ balls) never load completely into heap memory or pin a DB connection.
     */
    public void streamBallsSince(String matchId, int since, int pageSize, OutputStream outputStream) throws IOException {
        boolean acquired = false;
        if (replayGuard != null) {
            acquired = replayGuard.tryAcquire("http-stream-balls:" + matchId);
            if (!acquired) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "REPLAY_BUSY",
                        "Replay capacity temporarily busy; please retry.", 1);
            }
        }
        try {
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
        } finally {
            if (acquired) {
                replayGuard.release();
            }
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
