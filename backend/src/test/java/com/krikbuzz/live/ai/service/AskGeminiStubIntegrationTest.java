package com.krikbuzz.live.ai.service;

import com.krikbuzz.live.ai.client.GeminiClient;
import com.krikbuzz.live.ai.quota.GeminiRateLimiter;
import com.krikbuzz.live.match.controller.*;
import com.krikbuzz.live.match.dto.*;
import com.krikbuzz.live.match.entity.*;
import com.krikbuzz.live.match.repository.*;
import com.krikbuzz.live.match.service.*;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Live-style integration test spinning up a local HTTP stub for Gemini so the real
 * GeminiClient -> HTTP -> JSON -> AskService -> GroundingValidator pipeline is exercised end-to-end.
 */
class AskGeminiStubIntegrationTest {

    private static final Pattern ANY_DIGIT = Pattern.compile("\\d");
    private static final String TEAM_A = "Royal Hawks";
    private static final String TEAM_B = "Storm Riders";
    private static final String BATTER_A = "Aarav Mehta";
    private static final String BATTER_B = "Rohan Deshmukh";
    private static final String BOWLER_A = "Dylan Cole";

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private MatchRepository matchRepo;
    private BallRepository ballRepo;
    private AskService service;
    private AtomicInteger stubStatus;
    private AtomicReference<String> routerReplyText;
    private AtomicReference<String> phraserReplyText;

    @BeforeEach
    void setUp() throws IOException {
        stubStatus = new AtomicInteger(200);
        routerReplyText = new AtomicReference<>("{\"tool\":\"top_scorer\",\"args\":{}}");
        phraserReplyText = new AtomicReference<>("In Innings 1, " + BATTER_A + " leads with 10 runs.");

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/", this::handleGemini);
        server.start();

        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta/models/";
        GeminiClient geminiClient = new GeminiClient(mapper, "stub-api-key", "gemini-2.0-flash", baseUrl);
        GeminiRateLimiter rateLimiter = new GeminiRateLimiter(60, 2, System::currentTimeMillis);

        matchRepo = mock(MatchRepository.class);
        ballRepo = mock(BallRepository.class);
        service = new AskService(
                matchRepo, ballRepo, new ScoreboardService(), geminiClient, rateLimiter, mapper);

        Match demo = new Match("demo", TEAM_A + " vs " + TEAM_B, TEAM_A, TEAM_B,
                20, "LIVE", 1, 1, 1, Instant.now());
        when(matchRepo.findById("demo")).thenReturn(Optional.of(demo));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private void handleGemini(HttpExchange exchange) throws IOException {
        byte[] reqBytes = exchange.getRequestBody().readAllBytes();
        assertNotNull(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
        int status = stubStatus.get();
        String responseBody;
        if (status == 429) {
            responseBody = """
                    {"error":{"code":429,"message":"Quota exceeded for stub","status":"RESOURCE_EXHAUSTED"}}
                    """;
        } else {
            JsonNode root = mapper.readTree(reqBytes);
            String mime = root.path("generationConfig").path("responseMimeType").asText("");
            String text = "application/json".equals(mime) ? routerReplyText.get() : phraserReplyText.get();
            responseBody = mapper.writeValueAsString(java.util.Map.of(
                    "candidates", List.of(java.util.Map.of(
                            "content", java.util.Map.of(
                                    "parts", List.of(java.util.Map.of("text", text))
                            )
                    ))
            ));
        }
        byte[] out = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, out.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
        }
    }

    private Ball ball(int seq, int over, int ballInOver, String batter, String bowler,
                      int runsBatter, int extras, ExtraType type, boolean legal, boolean wicket) {
        return new Ball("demo", 1, seq, 1, over, ballInOver, batter, bowler,
                runsBatter, extras, type, legal, wicket, wicket ? "bowled" : null, null, Instant.now());
    }

    private List<Ball> fixtureBalls() {
        return List.of(
                ball(1, 0, 1, BATTER_A, BOWLER_A, 4, 0, ExtraType.NONE, true, false),
                ball(2, 0, 2, BATTER_A, BOWLER_A, 6, 0, ExtraType.NONE, true, false),
                ball(3, 0, 3, BATTER_B, BOWLER_A, 4, 0, ExtraType.NONE, true, false),
                ball(4, 0, 4, BATTER_B, BOWLER_A, 0, 0, ExtraType.NONE, true, true)
        );
    }

    @Test
    void exercisesLlmRouterMultipleTimesAgainstLocalGeminiStub() {
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1))
                .thenReturn(fixtureBalls());

        // 1. top_scorer via llm-router
        routerReplyText.set("{\"tool\":\"top_scorer\",\"args\":{}}");
        phraserReplyText.set("In Innings 1, " + BATTER_A + " is the top scorer with 10 runs.");
        AskService.AskOutcome r1 = service.askDetailed("demo", "Who is dominating the batting?");
        System.out.printf("[stub-integration] path=%s tool=%s q=\"Who is dominating the batting?\"%n", r1.path(), r1.tool());
        assertEquals("llm-router", r1.path());
        assertEquals("top_scorer", r1.tool());
        assertTrue(r1.answer().contains(BATTER_A));
        assertTrue(r1.answer().contains("10"));

        // 2. boundary_count via llm-router
        routerReplyText.set("{\"tool\":\"boundary_count\",\"args\":{}}");
        phraserReplyText.set("In Innings 1, batters hit 2 fours and 1 sixes (3 boundaries).");
        AskService.AskOutcome r2 = service.askDetailed("demo", "How many ropes cleared or reached?");
        System.out.printf("[stub-integration] path=%s tool=%s q=\"How many ropes cleared or reached?\"%n", r2.path(), r2.tool());
        assertEquals("llm-router", r2.path());
        assertEquals("boundary_count", r2.tool());
        assertTrue(r2.answer().contains("2 fours"));
        assertTrue(r2.answer().contains("1 sixes"));

        // 3. bowler_figures via llm-router
        routerReplyText.set("{\"tool\":\"bowler_figures\",\"args\":{\"name\":\"" + BOWLER_A + "\"}}");
        phraserReplyText.set("In Innings 1, " + BOWLER_A + " has 1/14 in 0.4 overs.");
        AskService.AskOutcome r3 = service.askDetailed("demo", "Give me the spell summary for the bowler");
        System.out.printf("[stub-integration] path=%s tool=%s q=\"Give me the spell summary for the bowler\"%n", r3.path(), r3.tool());
        assertEquals("llm-router", r3.path());
        assertEquals("bowler_figures", r3.tool());
        assertTrue(r3.answer().contains(BOWLER_A));
        assertTrue(r3.answer().contains("1/14"));
    }

    @Test
    void handlesEmptyMatchTieAndInningsOneRequiredRateWithoutNumber() {
        // Empty match
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1)).thenReturn(List.of());
        routerReplyText.set("{\"tool\":\"current_score\",\"args\":{}}");
        AskService.AskOutcome empty = service.askDetailed("demo", "What is the score?");
        System.out.printf("[stub-integration] path=%s tool=%s q=\"What is the score?\" (empty)%n", empty.path(), empty.tool());
        assertTrue(empty.answer().contains("No balls have been bowled yet"));

        // Tie for top scorer lists everyone tied
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1)).thenReturn(List.of(
                ball(1, 0, 1, BATTER_A, BOWLER_A, 6, 0, ExtraType.NONE, true, false),
                ball(2, 0, 2, BATTER_B, BOWLER_A, 6, 0, ExtraType.NONE, true, false)
        ));
        routerReplyText.set("{\"tool\":\"top_scorer\",\"args\":{}}");
        phraserReplyText.set("In Innings 1, " + BATTER_A + " and " + BATTER_B + " are tied with 6 runs each.");
        AskService.AskOutcome tied = service.askDetailed("demo", "Who is the top scorer?");
        System.out.printf("[stub-integration] path=%s tool=%s q=\"Who is the top scorer?\" (tie)%n", tied.path(), tied.tool());
        assertEquals("llm-router", tied.path());
        assertTrue(tied.answer().contains(BATTER_A));
        assertTrue(tied.answer().contains(BATTER_B));
        assertTrue(tied.answer().toLowerCase().contains("tied"));

        // Required run rate during Innings 1 -> says it applies only in second innings, NO digits
        routerReplyText.set("{\"tool\":\"target_and_required_rate\",\"args\":{}}");
        phraserReplyText.set("bad ungrounded 99");
        AskService.AskOutcome rrr = service.askDetailed("demo", "What is the required run rate?");
        System.out.printf("[stub-integration] path=%s tool=%s q=\"What is the required run rate?\" (inn1)%n", rrr.path(), rrr.tool());
        assertTrue(rrr.answer().toLowerCase().contains("second innings"));
        assertFalse(ANY_DIGIT.matcher(rrr.answer()).find(),
                "Innings 1 required-run-rate reply must contain no digits, got: " + rrr.answer());
    }

    @Test
    void logsHttp429AndFallsBackToKeywordRouter() {
        when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1))
                .thenReturn(fixtureBalls());
        stubStatus.set(429);

        Logger geminiLogger = (Logger) LoggerFactory.getLogger(GeminiClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        geminiLogger.addAppender(appender);
        try {
            AskService.AskOutcome res = service.askDetailed("demo", "What is the score?");
            System.out.printf("[stub-integration] path=%s tool=%s q=\"What is the score?\" (HTTP 429)%n", res.path(), res.tool());
            assertEquals("keyword-router", res.path());
            assertEquals("current_score", res.tool());
            assertTrue(res.answer().contains("14/1"));
            boolean logged429 = appender.list.stream()
                    .anyMatch(e -> e.getFormattedMessage().contains("status=429"));
            assertTrue(logged429, "Expected GeminiClient warning log containing status=429");
        } finally {
            geminiLogger.detachAppender(appender);
        }
    }
}
