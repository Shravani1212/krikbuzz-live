package com.krikbuzz.live.match.service;

import com.krikbuzz.live.match.entity.Ball;
import com.krikbuzz.live.match.entity.Match;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.match.repository.MatchRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-memory snapshot and pre-serialized JSON cache for GET /api/matches and GET /api/matches/{id}.
 * Updated immediately after each simulated ball commits, loaded once at startup, and refreshed
 * from SQL off the request thread at most every 5 s as a safety net.
 */
@Component
@Order(2)
public class MatchSnapshotStore implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MatchSnapshotStore.class);

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScoreboardService scoreboardService;
    private final ObjectMapper objectMapper;

    private final ConcurrentHashMap<String, MatchSnapshot> snapshots = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CachedResponse> perMatchResponses = new ConcurrentHashMap<>();
    private final AtomicBoolean refreshing = new AtomicBoolean(false);
    private final Object rebuildLock = new Object();

    private volatile CachedResponse listResponse;

    @Autowired
    public MatchSnapshotStore(MatchRepository matchRepository,
                              BallRepository ballRepository,
                              ScoreboardService scoreboardService,
                              ObjectMapper objectMapper) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scoreboardService = scoreboardService;
        this.objectMapper = objectMapper;
        this.listResponse = buildCachedResponse("{\"matches\":[]}".getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public void run(ApplicationArguments args) {
        refreshFromDb();
    }

    @Scheduled(
            fixedDelayString = "${app.snapshot.refresh-interval-ms:5000}",
            initialDelayString = "${app.snapshot.refresh-interval-ms:5000}"
    )
    public void scheduledRefresh() {
        refreshFromDb();
    }

    /**
     * Loads all matches and their current-innings snapshot from SQL off the request thread.
     * On any DB/pool error, logs a warning and keeps serving the last valid snapshot.
     */
    public void refreshFromDb() {
        if (!refreshing.compareAndSet(false, true)) {
            return;
        }
        try {
            List<Match> matches = matchRepository.findAll();
            boolean changed = false;
            Set<String> seenIds = new HashSet<>();

            for (Match match : matches) {
                seenIds.add(match.getId());
                List<Ball> currentInningsBalls = ballRepository.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc(
                        match.getId(), match.getGameNumber(), match.getCurrentInnings());
                ScoreboardService.Scoreboard scoreboard = scoreboardService.compute(currentInningsBalls);
                int lastSeq = ballRepository.findMaxSeqByMatchId(match.getId());

                List<String> currentBatters = extractRecentBatters(currentInningsBalls);
                String currentBowler = currentInningsBalls.isEmpty()
                        ? null
                        : currentInningsBalls.get(currentInningsBalls.size() - 1).getBowler();

                MatchSnapshot next = new MatchSnapshot(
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
                        scoreboard,
                        currentBatters,
                        currentBowler
                );
                MatchSnapshot prev = snapshots.put(match.getId(), next);
                if (!next.equals(prev)) {
                    changed = true;
                }
            }

            // Remove matches that no longer exist in DB
            if (snapshots.keySet().removeIf(id -> !seenIds.contains(id))) {
                changed = true;
            }

            if (changed || perMatchResponses.size() != snapshots.size()) {
                rebuildSerializedCaches();
            }
        } catch (Exception ex) {
            log.warn("Match snapshot SQL refresh failed; continuing to serve last snapshot: {}", ex.getMessage());
        } finally {
            refreshing.set(false);
        }
    }

    /**
     * Immediately updates the in-memory snapshot and pre-serialized JSON right after a ball commits
     * in BallSimulator (no extra SQL queries).
     */
    public void updateAfterBall(Match match,
                                ScoreboardService.Scoreboard scoreboard,
                                int lastSeq,
                                List<String> currentBatters,
                                String currentBowler) {
        try {
            List<String> safeBatters = currentBatters == null ? List.of() : List.copyOf(currentBatters);
            MatchSnapshot next = new MatchSnapshot(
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
                    scoreboard,
                    safeBatters,
                    currentBowler
            );
            MatchSnapshot prev = snapshots.put(match.getId(), next);
            if (!next.equals(prev)) {
                rebuildSerializedCaches();
            }
        } catch (Exception ex) {
            log.warn("Failed to update match snapshot after ball seq={} for match={}: {}",
                    lastSeq, match.getId(), ex.getMessage());
        }
    }

    public CachedResponse getListResponse() {
        return listResponse;
    }

    public Optional<CachedResponse> getMatchResponse(String matchId) {
        return Optional.ofNullable(perMatchResponses.get(matchId));
    }

    public Optional<MatchSnapshot> getSnapshot(String matchId) {
        return Optional.ofNullable(snapshots.get(matchId));
    }

    public List<MatchService.MatchDto> listMatchDtos() {
        List<MatchSnapshot> ordered = sortedSnapshots();
        List<MatchService.MatchDto> out = new ArrayList<>(ordered.size());
        for (MatchSnapshot s : ordered) {
            out.add(s.toDto());
        }
        return out;
    }

    public boolean exists(String matchId) {
        return snapshots.containsKey(matchId);
    }

    private void rebuildSerializedCaches() {
        synchronized (rebuildLock) {
            List<MatchSnapshot> ordered = sortedSnapshots();
            List<MatchService.MatchDto> dtos = new ArrayList<>(ordered.size());
            Set<String> activeIds = new HashSet<>(ordered.size());

            for (MatchSnapshot snap : ordered) {
                activeIds.add(snap.id());
                MatchService.MatchDto dto = snap.toDto();
                dtos.add(dto);
                try {
                    byte[] matchBytes = objectMapper.writeValueAsBytes(dto);
                    perMatchResponses.put(snap.id(), buildCachedResponse(matchBytes));
                } catch (Exception ex) {
                    log.warn("Failed to serialize snapshot for match={}: {}", snap.id(), ex.getMessage());
                }
            }
            perMatchResponses.keySet().removeIf(id -> !activeIds.contains(id));

            try {
                byte[] listBytes = objectMapper.writeValueAsBytes(Map.of("matches", dtos));
                listResponse = buildCachedResponse(listBytes);
            } catch (Exception ex) {
                log.warn("Failed to serialize match list snapshot: {}", ex.getMessage());
            }
        }
    }

    private List<MatchSnapshot> sortedSnapshots() {
        List<MatchSnapshot> list = new ArrayList<>(snapshots.values());
        list.sort(Comparator.comparing(MatchSnapshot::id));
        return list;
    }

    private CachedResponse buildCachedResponse(byte[] jsonBytes) {
        String etag = computeEtag(jsonBytes);
        return new CachedResponse(jsonBytes, etag);
    }

    private static String computeEtag(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(18);
            sb.append('"');
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            sb.append('"');
            return sb.toString();
        } catch (Exception ex) {
            return "\"" + Integer.toHexString(Arrays.hashCode(bytes)) + "\"";
        }
    }

    private static List<String> extractRecentBatters(List<Ball> inningsBalls) {
        if (inningsBalls == null || inningsBalls.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> recent = new LinkedHashSet<>();
        for (int i = inningsBalls.size() - 1; i >= 0 && recent.size() < 2; i--) {
            Ball b = inningsBalls.get(i);
            if (!b.isWicket() && b.getBatter() != null && !b.getBatter().isBlank()) {
                recent.add(b.getBatter());
            }
        }
        return List.copyOf(recent);
    }

    public record MatchSnapshot(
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
            ScoreboardService.Scoreboard scoreboard,
            List<String> currentBatters,
            String currentBowler
    ) {
        public MatchService.MatchDto toDto() {
            return new MatchService.MatchDto(
                    id, title, teamA, teamB, oversPerInnings, status,
                    gameNumber, currentInnings, currentOver, lastSeq, scoreboard
            );
        }
    }

    public record CachedResponse(byte[] jsonBytes, String eTag) {}
}
