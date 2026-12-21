package com.krikbuzz.live.match;

import com.krikbuzz.live.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class MatchService {

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final ScoreboardService scoreboardService;

    public MatchService(MatchRepository matchRepository,
                        BallRepository ballRepository,
                        ScoreboardService scoreboardService) {
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.scoreboardService = scoreboardService;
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

    @Transactional(readOnly = true)
    public List<BallDto> getBallsSince(String matchId, int since) {
        findMatchOrThrow(matchId);
        List<Ball> balls = ballRepository.findByMatchIdAndSeqGreaterThanOrderBySeqAsc(matchId, since);
        return balls.stream()
                .map(b -> BallDto.from(b, null))
                .toList();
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
