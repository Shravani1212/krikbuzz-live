package com.krikbuzz.live.ai.service;

import com.krikbuzz.live.ai.client.LlmClient;
import com.krikbuzz.live.ai.client.TaskRoutingLlmClient;
import com.krikbuzz.live.ai.entity.InningsSummary;
import com.krikbuzz.live.ai.quota.GeminiRateLimiter;
import com.krikbuzz.live.ai.quota.LlmBudget;
import com.krikbuzz.live.ai.repository.InningsSummaryRepository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.match.repository.BallRepository;
import com.krikbuzz.live.ws.MatchHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executor;

@Service
public class InningsSummaryService {

    private static final Logger log = LoggerFactory.getLogger(InningsSummaryService.class);
    private static final Duration GEMINI_TIMEOUT = Duration.ofSeconds(3);
    private static final int HIGHLIGHT_COUNT = 3;

    private static final String SYSTEM_INSTRUCTION = """
            You are a crisp cricket broadcast summarizer.
            Given ONLY the JSON facts for a completed innings, write EXACTLY 3 short factual highlights.
            Use ONLY the player names and numbers present in the JSON facts.
            Do NOT invent, round, calculate, or add any other name, number, record, or opinion.
            Respond with STRICT JSON only: {"highlights": ["highlight 1", "highlight 2", "highlight 3"]}
            """;

    private final BallRepository ballRepository;
    private final InningsSummaryRepository summaryRepository;
    private final LlmClient geminiClient;
    private final GeminiRateLimiter rateLimiter;
    private final LlmBudget llmBudget;
    private final MatchHub matchHub;
    private final ObjectMapper objectMapper;
    private final Executor executor;

    @Autowired
    public InningsSummaryService(BallRepository ballRepository,
                                 InningsSummaryRepository summaryRepository,
                                 LlmClient geminiClient,
                                 LlmBudget llmBudget,
                                 MatchHub matchHub,
                                 ObjectMapper objectMapper,
                                 @Qualifier("commentaryExecutor") Executor executor) {
        this(ballRepository, summaryRepository, geminiClient, null, llmBudget, matchHub, objectMapper, executor);
    }

    public InningsSummaryService(BallRepository ballRepository,
                                 InningsSummaryRepository summaryRepository,
                                 LlmClient geminiClient,
                                 GeminiRateLimiter rateLimiter,
                                 MatchHub matchHub,
                                 ObjectMapper objectMapper,
                                 Executor executor) {
        this(ballRepository, summaryRepository, geminiClient, rateLimiter, null, matchHub, objectMapper, executor);
    }

    private InningsSummaryService(BallRepository ballRepository,
                                  InningsSummaryRepository summaryRepository,
                                  LlmClient geminiClient,
                                  GeminiRateLimiter rateLimiter,
                                  LlmBudget llmBudget,
                                  MatchHub matchHub,
                                  ObjectMapper objectMapper,
                                  Executor executor) {
        this.ballRepository = ballRepository;
        this.summaryRepository = summaryRepository;
        this.geminiClient = geminiClient;
        this.rateLimiter = rateLimiter;
        this.llmBudget = llmBudget;
        this.matchHub = matchHub;
        this.objectMapper = objectMapper;
        this.executor = executor;
    }

    private boolean tryAcquireSummaryBudget() {
        if (llmBudget != null) {
            return llmBudget.tryAcquire(LlmBudget.Category.SUMMARY);
        }
        return rateLimiter == null || rateLimiter.tryAcquire(GeminiRateLimiter.Priority.LOW);
    }

    /**
     * Non-blocking async trigger called strictly AFTER the innings-ending ball is broadcast.
     * Never throws into the simulator loop.
     */
    public void enqueue(String matchId, int gameNumber, int innings) {
        try {
            executor.execute(() -> generateAndBroadcast(matchId, gameNumber, innings));
        } catch (Exception ex) {
            log.warn("Failed to enqueue innings summary for match={} game={} innings={}: {}",
                    matchId, gameNumber, innings, ex.getMessage());
        }
    }

    public Optional<InningsSummaryDto> generateAndBroadcast(String matchId, int gameNumber, int innings) {
        try {
            if (summaryRepository.existsByMatchIdAndGameNumberAndInnings(matchId, gameNumber, innings)) {
                return Optional.empty();
            }

            InningsFacts facts = computeFacts(matchId, gameNumber, innings);
            if (facts == null) {
                log.info("Skipping innings summary for empty innings match={} game={} innings={}",
                        matchId, gameNumber, innings);
                return Optional.empty();
            }

            List<String> highlights;
            String source;
            Optional<List<String>> aiHighlights = tryGenerateAiHighlights(facts, matchId, gameNumber, innings);
            if (aiHighlights.isPresent()) {
                highlights = aiHighlights.get();
                source = "ai";
            } else {
                highlights = buildTemplateHighlights(facts);
                source = "template";
            }

            String serializedHighlights = objectMapper.writeValueAsString(highlights);
            InningsSummary saved;
            try {
                saved = summaryRepository.save(new InningsSummary(
                        matchId, gameNumber, innings, serializedHighlights, Instant.now()));
            } catch (DataIntegrityViolationException ex) {
                log.info("Innings summary already persisted concurrently for match={} game={} innings={}",
                        matchId, gameNumber, innings);
                return Optional.empty();
            }

            InningsSummaryDto dto = new InningsSummaryDto(
                    saved.getId(),
                    saved.getMatchId(),
                    saved.getGameNumber(),
                    saved.getInnings(),
                    highlights,
                    source,
                    saved.getCreatedAt()
            );
            broadcast(dto);
            log.info("innings_summary match={} game={} innings={} source={}",
                    matchId, gameNumber, innings, source);
            return Optional.of(dto);
        } catch (Exception ex) {
            log.error("Failed to generate innings summary for match={} game={} innings={}: {}",
                    matchId, gameNumber, innings, ex.getMessage());
            return Optional.empty();
        }
    }

    @Transactional(readOnly = true)
    public List<InningsSummaryDto> getSummaries(String matchId) {
        List<InningsSummary> rows = summaryRepository.findByMatchIdOrderByGameNumberDescInningsDesc(matchId);
        List<InningsSummaryDto> result = new ArrayList<>(rows.size());
        for (InningsSummary row : rows) {
            List<String> highlights = parseStoredHighlights(row.getSummary());
            result.add(new InningsSummaryDto(
                    row.getId(),
                    row.getMatchId(),
                    row.getGameNumber(),
                    row.getInnings(),
                    highlights,
                    null,
                    row.getCreatedAt()
            ));
        }
        return result;
    }

    InningsFacts computeFacts(String matchId, int gameNumber, int innings) {
        BallRepository.InningsTotalsRow totals = ballRepository.findInningsTotals(matchId, gameNumber, innings);
        if (totals == null || totals.getBallCount() == null || totals.getBallCount() == 0L) {
            return null;
        }

        long totalRuns = totals.getTotalRuns() == null ? 0L : totals.getTotalRuns();
        long wickets = totals.getWickets() == null ? 0L : totals.getWickets();
        long legalBalls = totals.getLegalBalls() == null ? 0L : totals.getLegalBalls();
        String overs = (legalBalls / 6) + "." + (legalBalls % 6);
        long fours = totals.getFours() == null ? 0L : totals.getFours();
        long sixes = totals.getSixes() == null ? 0L : totals.getSixes();
        long extras = totals.getExtras() == null ? 0L : totals.getExtras();
        long wides = totals.getWides() == null ? 0L : totals.getWides();
        long noBalls = totals.getNoBalls() == null ? 0L : totals.getNoBalls();

        List<BallRepository.BatterSummaryRow> batters = ballRepository.findBatterSummaries(matchId, gameNumber, innings);
        List<String> topScorers = new ArrayList<>();
        long topScorerRuns = 0L;
        long topScorerBalls = 0L;
        if (batters != null && !batters.isEmpty()) {
            topScorerRuns = batters.get(0).getRuns() == null ? 0L : batters.get(0).getRuns();
            topScorerBalls = batters.get(0).getBalls() == null ? 0L : batters.get(0).getBalls();
            for (BallRepository.BatterSummaryRow b : batters) {
                long r = b.getRuns() == null ? 0L : b.getRuns();
                if (r == topScorerRuns) {
                    topScorers.add(b.getPlayer());
                } else {
                    break;
                }
            }
        }

        List<BallRepository.BowlerSummaryRow> bowlers = ballRepository.findBowlerSummaries(matchId, gameNumber, innings);
        String bestBowler = null;
        long bestBowlerWickets = 0L;
        long bestBowlerRuns = 0L;
        String bestBowlerOvers = "0.0";
        if (bowlers != null && !bowlers.isEmpty()) {
            BallRepository.BowlerSummaryRow top = bowlers.get(0);
            bestBowler = top.getPlayer();
            bestBowlerWickets = top.getWickets() == null ? 0L : top.getWickets();
            bestBowlerRuns = top.getRunsConceded() == null ? 0L : top.getRunsConceded();
            long bl = top.getLegalBalls() == null ? 0L : top.getLegalBalls();
            bestBowlerOvers = (bl / 6) + "." + (bl % 6);
        }

        List<BallRepository.OverSummaryRow> oversList = ballRepository.findOverSummaries(matchId, gameNumber, innings);
        Integer highestOver = null;
        long highestOverRuns = 0L;
        if (oversList != null && !oversList.isEmpty()) {
            highestOver = oversList.get(0).getOverNumber();
            highestOverRuns = oversList.get(0).getRuns() == null ? 0L : oversList.get(0).getRuns();
        }

        return new InningsFacts(
                innings,
                totalRuns,
                wickets,
                overs,
                fours,
                sixes,
                extras,
                wides,
                noBalls,
                topScorers,
                topScorerRuns,
                topScorerBalls,
                bestBowler,
                bestBowlerWickets,
                bestBowlerRuns,
                bestBowlerOvers,
                highestOver,
                highestOverRuns
        );
    }

    private Optional<List<String>> tryGenerateAiHighlights(InningsFacts facts, String matchId, int gameNumber, int innings) {
        if (!geminiClient.isConfigured()) {
            log.info("GEMINI_API_KEY not configured; using template innings summary for match={} game={} innings={}",
                    matchId, gameNumber, innings);
            return Optional.empty();
        }
        if (llmBudget != null && geminiClient instanceof TaskRoutingLlmClient) {
            LlmBudget.DailyCounts counts = llmBudget.dailyCounts();
            if (!geminiClient.hasAvailableCandidate(
                    LlmBudget.Category.SUMMARY, false,
                    counts.commentary(), llmBudget.commentaryDailyMax(),
                    counts.summary(), llmBudget.summaryDailyMax())) {
                log.info("innings_summary path=template_budget match={} game={} innings={}",
                        matchId, gameNumber, innings);
                return Optional.empty();
            }
        }
        if (!tryAcquireSummaryBudget()) {
            log.warn("LLM budget reached during innings summary; using template");
            return Optional.empty();
        }
        try {
            String factsJson = objectMapper.writeValueAsString(facts);
            String prompt = "Innings facts JSON:\n" + factsJson;
            String raw = geminiClient instanceof TaskRoutingLlmClient
                    ? geminiClient.generateJsonForTask(LlmBudget.Category.SUMMARY, SYSTEM_INSTRUCTION, prompt, GEMINI_TIMEOUT)
                    : geminiClient.generateJson(SYSTEM_INSTRUCTION, prompt, GEMINI_TIMEOUT);
            JsonNode root = objectMapper.readTree(raw);
            JsonNode arr = root.path("highlights");
            if (!arr.isArray() || arr.size() != HIGHLIGHT_COUNT) {
                log.warn("Innings summary rejected: expected {} highlights, got {}",
                        HIGHLIGHT_COUNT, arr.isArray() ? arr.size() : "non-array");
                return Optional.empty();
            }

            Set<String> allowedNumbers = collectAllowedNumbers(facts);
            Set<String> allowedNames = collectAllowedNames(facts);
            List<String> validated = new ArrayList<>(HIGHLIGHT_COUNT);
            for (JsonNode item : arr) {
                if (!item.isTextual() || item.asText().isBlank()) {
                    log.warn("Innings summary rejected: blank highlight item");
                    return Optional.empty();
                }
                String line = item.asText().trim();
                if (!GroundingValidator.allNumbersAllowed(line, allowedNumbers)) {
                    log.warn("Innings summary rejected: ungrounded number in '{}'", line);
                    return Optional.empty();
                }
                if (!GroundingValidator.allNamesAllowed(line, allowedNames)) {
                    log.warn("Innings summary rejected: ungrounded name in '{}'", line);
                    return Optional.empty();
                }
                validated.add(line);
            }
            return Optional.of(validated);
        } catch (Exception ex) {
            log.warn("Gemini innings summary failed ({}); using template", ex.getMessage());
            return Optional.empty();
        }
    }

    List<String> buildTemplateHighlights(InningsFacts f) {
        String h1 = String.format(
                "Innings %d finished on %d/%d in %s overs, with %d fours, %d sixes, and %d extras (%d wides, %d no-balls).",
                f.innings(), f.totalRuns(), f.wickets(), f.overs(), f.fours(), f.sixes(),
                f.extras(), f.wides(), f.noBalls());

        String h2;
        if (f.topScorers().isEmpty()) {
            h2 = String.format("Innings %d recorded %d runs with no batter runs logged.", f.innings(), f.totalRuns());
        } else if (f.topScorers().size() == 1) {
            h2 = String.format("%s led the batting with %d runs (%d balls).",
                    f.topScorers().get(0), f.topScorerRuns(), f.topScorerBalls());
        } else {
            h2 = String.format("Top scorers tied on %d runs: %s.",
                    f.topScorerRuns(), String.join(", ", f.topScorers()));
        }

        String h3;
        if (f.bestBowler() != null && f.highestOver() != null) {
            h3 = String.format("%s was the pick of the bowlers with %d/%d (%s ov); highest-scoring over was over %d with %d runs.",
                    f.bestBowler(), f.bestBowlerWickets(), f.bestBowlerRuns(), f.bestBowlerOvers(),
                    f.highestOver() + 1, f.highestOverRuns());
        } else if (f.bestBowler() != null) {
            h3 = String.format("%s led the bowling with %d/%d (%s ov).",
                    f.bestBowler(), f.bestBowlerWickets(), f.bestBowlerRuns(), f.bestBowlerOvers());
        } else {
            h3 = String.format("Extras totaled %d (%d wides, %d no-balls).",
                    f.extras(), f.wides(), f.noBalls());
        }

        return List.of(h1, h2, h3);
    }

    private Set<String> collectAllowedNumbers(InningsFacts f) {
        Set<String> allowed = new HashSet<>();
        Collections.addAll(allowed,
                String.valueOf(f.innings()),
                String.valueOf(f.totalRuns()),
                String.valueOf(f.wickets()),
                f.overs(),
                String.valueOf(f.fours()),
                String.valueOf(f.sixes()),
                String.valueOf(f.extras()),
                String.valueOf(f.wides()),
                String.valueOf(f.noBalls()),
                String.valueOf(f.topScorerRuns()),
                String.valueOf(f.topScorerBalls()),
                String.valueOf(f.bestBowlerWickets()),
                String.valueOf(f.bestBowlerRuns()),
                f.bestBowlerOvers(),
                String.valueOf(f.highestOverRuns())
        );
        for (String part : f.overs().split("\\.")) allowed.add(part);
        for (String part : f.bestBowlerOvers().split("\\.")) allowed.add(part);
        if (f.highestOver() != null) {
            allowed.add(String.valueOf(f.highestOver()));
            allowed.add(String.valueOf(f.highestOver() + 1));
        }
        return allowed;
    }

    private Set<String> collectAllowedNames(InningsFacts f) {
        Set<String> names = new HashSet<>(f.topScorers());
        if (f.bestBowler() != null) {
            names.add(f.bestBowler());
        }
        return names;
    }

    private List<String> parseStoredHighlights(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(raw, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of(raw);
        }
    }

    private void broadcast(InningsSummaryDto dto) {
        try {
            InningsSummaryMessage msg = new InningsSummaryMessage(
                    "innings_summary",
                    dto.matchId(),
                    dto.gameNumber(),
                    dto.innings(),
                    dto.highlights(),
                    dto.source(),
                    dto.createdAt()
            );
            matchHub.broadcast(dto.matchId(), objectMapper.writeValueAsString(msg));
        } catch (Exception ex) {
            log.warn("Failed to broadcast innings summary for match={} game={} innings={}: {}",
                    dto.matchId(), dto.gameNumber(), dto.innings(), ex.getMessage());
        }
    }

    public record InningsFacts(
            int innings,
            long totalRuns,
            long wickets,
            String overs,
            long fours,
            long sixes,
            long extras,
            long wides,
            long noBalls,
            List<String> topScorers,
            long topScorerRuns,
            long topScorerBalls,
            String bestBowler,
            long bestBowlerWickets,
            long bestBowlerRuns,
            String bestBowlerOvers,
            Integer highestOver,
            long highestOverRuns
    ) {}

    public record InningsSummaryDto(
            Long id,
            String matchId,
            int gameNumber,
            int innings,
            List<String> highlights,
            String source,
            Instant createdAt
    ) {}

    public record InningsSummaryMessage(
            String type,
            String matchId,
            int gameNumber,
            int innings,
            List<String> highlights,
            String source,
            Instant createdAt
    ) {}
}
