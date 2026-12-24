package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.quota.GeminiRateLimiter;
import com.krikbuzz.live.ai.service.AskService;
import com.krikbuzz.live.match.controller.*;
import com.krikbuzz.live.match.dto.*;
import com.krikbuzz.live.match.entity.*;
import com.krikbuzz.live.match.repository.*;
import com.krikbuzz.live.match.service.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GroqClientStubIntegrationTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    private HttpServer startStub(int status, String responseJson,
                                 AtomicReference<String> authHeader,
                                 AtomicReference<String> requestBody) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/openai/v1/chat/completions", exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = responseJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        return server;
    }

    @Test
    void sendsBearerAuthJsonFormatAndRoutesAskViaGroqStub() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/openai/v1/chat/completions", exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            String req = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBody.set(req);
            boolean isJsonCall = req.contains("\"response_format\"");
            String content = isJsonCall
                    ? "{\\\"tool\\\":\\\"top_scorer\\\",\\\"args\\\":{}}"
                    : "In Innings 1, Aarav Mehta is the top scorer with 6 runs.";
            String body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + content + "\"}}]}";
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/chat/completions";
            GroqClient client = new GroqClient(mapper, "stub-groq-key", "llama-3.1-8b-instant", url);

            String json = client.generateJson("sys", "Who leads?", Duration.ofSeconds(3));
            assertEquals("{\"tool\":\"top_scorer\",\"args\":{}}", json);
            assertEquals("Bearer stub-groq-key", authHeader.get());

            JsonNode sent = mapper.readTree(requestBody.get());
            assertEquals("llama-3.1-8b-instant", sent.path("model").asText());
            assertEquals("json_object", sent.path("response_format").path("type").asText());
            assertEquals("low", sent.path("reasoning_effort").asText());
            assertEquals(800, sent.path("max_tokens").asInt());

            // Text call must send reasoning_effort="low" and max_tokens=600
            client.generateText("sys", "commentate", Duration.ofSeconds(3));
            JsonNode textSent = mapper.readTree(requestBody.get());
            assertEquals("low", textSent.path("reasoning_effort").asText());
            assertEquals(600, textSent.path("max_tokens").asInt());

            // Verify AskService works end-to-end with GroqClient (both router and phraser)
            MatchRepository matchRepo = mock(MatchRepository.class);
            BallRepository ballRepo = mock(BallRepository.class);
            when(matchRepo.findById("demo")).thenReturn(Optional.of(
                    new Match("demo", "Royal Hawks vs Storm Riders", "Royal Hawks", "Storm Riders",
                            20, "LIVE", 1, 1, 1, Instant.now())));
            when(ballRepo.findByMatchIdAndGameNumberAndInningsOrderBySeqAsc("demo", 1, 1)).thenReturn(List.of(
                    new Ball("demo", 1, 1, 1, 0, 1, "Aarav Mehta", "Dylan Cole",
                            6, 0, ExtraType.NONE, true, false, null, null, Instant.now())
            ));
            AskService askService = new AskService(matchRepo, ballRepo, new ScoreboardService(),
                    client, new GeminiRateLimiter(30, 2, System::currentTimeMillis), mapper);
            String answer = askService.ask("demo", "Who is dominating the bat?");
            assertTrue(answer.contains("Aarav Mehta"), "Expected Aarav Mehta in: " + answer);
            assertTrue(answer.contains("6"), "Expected 6 in: " + answer);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void logsHttp429WithoutLeakingKey() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        String errorBody = """
                {
                  "error": {
                    "message": "Rate limit reached for model llama-3.1-8b-instant",
                    "type": "tokens",
                    "code": "rate_limit_exceeded"
                  }
                }
                """;
        HttpServer server = startStub(429, errorBody, authHeader, requestBody);
        Logger logger = (Logger) LoggerFactory.getLogger(GroqClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/chat/completions";
            GroqClient client = new GroqClient(mapper, "super-secret-groq-key", "llama-3.1-8b-instant", url);

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> client.generateText("sys", "hi", Duration.ofSeconds(3)));
            assertTrue(ex.getMessage().contains("Groq HTTP 429"));
            assertFalse(ex.getMessage().contains("super-secret-groq-key"));

            assertTrue(appender.list.stream().anyMatch(
                    e -> e.getLevel() == Level.WARN
                            && e.getFormattedMessage().contains("status=429")
                            && !e.getFormattedMessage().contains("super-secret-groq-key")));
        } finally {
            logger.detachAppender(appender);
            server.stop(0);
        }
    }

    @Test
    void rejectsEmptyContentWithReasoningAndLogsFinishReasonAndReasoningTokens() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        String body = """
                {
                  "choices": [
                    {
                      "finish_reason": "length",
                      "message": {
                        "role": "assistant",
                        "content": "",
                        "reasoning": "Thinking deeply about the cricket match stats..."
                      }
                    }
                  ],
                  "usage": {
                    "completion_tokens_details": {
                      "reasoning_tokens": 598
                    }
                  }
                }
                """;
        HttpServer server = startStub(200, body, authHeader, requestBody);
        Logger logger = (Logger) LoggerFactory.getLogger(GroqClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/chat/completions";
            GroqClient client = new GroqClient(mapper, "stub-groq-key", "openai/gpt-oss-20b", url);

            RuntimeException ex = assertThrows(RuntimeException.class,
                    () -> client.generateText("sys", "commentate", Duration.ofSeconds(3)));
            assertTrue(ex.getMessage().contains("finish_reason=length"));
            assertTrue(ex.getMessage().contains("reasoning_tokens=598"));

            long warnCount = appender.list.stream()
                    .filter(e -> e.getLevel() == Level.WARN
                            && e.getFormattedMessage().contains("finish_reason=length")
                            && e.getFormattedMessage().contains("reasoning_tokens=598"))
                    .count();
            assertEquals(1, warnCount, "Expected exactly one WARN with finish_reason and reasoning_tokens");
        } finally {
            logger.detachAppender(appender);
            server.stop(0);
        }
    }

    @Test
    void stripsThinkBlocksAndIgnoresReasoningFieldBeforeReturningJson() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        String body = """
                {
                  "choices": [
                    {
                      "finish_reason": "stop",
                      "message": {
                        "role": "assistant",
                        "reasoning": "Ignore me completely.",
                        "content": "<think>some hidden reasoning</think>\\n{\\"tool\\":\\"current_score\\",\\"args\\":{}}"
                      }
                    }
                  ]
                }
                """;
        HttpServer server = startStub(200, body, authHeader, requestBody);
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/chat/completions";
            GroqClient client = new GroqClient(mapper, "stub-groq-key", "openai/gpt-oss-20b", url);

            String result = client.generateJson("sys", "score?", Duration.ofSeconds(3));
            assertEquals("{\"tool\":\"current_score\",\"args\":{}}", result);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void http404PutsProviderInTenMinuteCooldownAndFallsBack() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        String err404 = """
                {
                  "error": {
                    "message": "The model `openai/gpt-oss-20b` does not exist",
                    "code": "model_not_found"
                  }
                }
                """;
        HttpServer server = startStub(404, err404, authHeader, requestBody);
        Logger fallbackLog = (Logger) LoggerFactory.getLogger(FallbackLlmClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        fallbackLog.addAppender(appender);
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1/chat/completions";
            GroqClient groq = new GroqClient(mapper, "stub-groq-key", "openai/gpt-oss-20b", url);
            LlmClient gemini = mock(LlmClient.class);
            when(gemini.isConfigured()).thenReturn(true);
            when(gemini.model()).thenReturn("gemini-3.5-flash-lite");
            when(gemini.generateText(anyString(), anyString(), any())).thenReturn("Fallback reply");

            java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong(1_000L);
            FallbackLlmClient chain = new FallbackLlmClient(
                    List.of(
                            new FallbackLlmClient.NamedProvider("groq", groq),
                            new FallbackLlmClient.NamedProvider("gemini", gemini)
                    ),
                    60_000L,
                    10 * 60_000L,
                    clock::get
            );

            assertEquals("Fallback reply", chain.generateText("sys", "hi", Duration.ofSeconds(3)));
            // 5 minutes later: still within 10-minute cooldown -> Groq is skipped!
            clock.addAndGet(5 * 60_000L);
            assertEquals("Fallback reply", chain.generateText("sys", "hi again", Duration.ofSeconds(3)));

            long warnCount = appender.list.stream()
                    .filter(e -> e.getLevel() == Level.WARN
                            && e.getFormattedMessage().contains("openai/gpt-oss-20b")
                            && e.getFormattedMessage().contains("skipping for 10m"))
                    .count();
            assertEquals(1, warnCount, "Expected exactly one WARN with model name for 404 cooldown");
        } finally {
            fallbackLog.detachAppender(appender);
            server.stop(0);
        }
    }
}
