package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.quota.ModelQuotaRegistry;
import com.krikbuzz.live.ai.quota.RateLimitParser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * Groq OpenAI-compatible chat completions client tuned for reasoning models (e.g. openai/gpt-oss-20b).
 * Reads x-ratelimit-remaining-requests / limit / reset headers on every response and parses 429
 * RPD/RPM retry durations into LlmRateLimitException. Never logs the API key.
 */
@Component
public class GroqClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GroqClient.class);
    static final String PROVIDER_NAME = "groq";
    static final String DEFAULT_BASE_URL = "https://api.groq.com/openai/v1/chat/completions";
    static final String DEFAULT_MODEL = "openai/gpt-oss-20b";
    static final int TEXT_MAX_TOKENS = 600;
    static final int JSON_MAX_TOKENS = 800;

    static final String HEADER_REMAINING_REQUESTS = "x-ratelimit-remaining-requests";
    static final String HEADER_LIMIT_REQUESTS = "x-ratelimit-limit-requests";
    static final String HEADER_RESET_REQUESTS = "x-ratelimit-reset-requests";

    private static final Pattern THINK_BLOCK_PATTERN =
            Pattern.compile("<think>.*?</think>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern UNCLOSED_THINK_PATTERN =
            Pattern.compile("<think>.*$", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;
    private final String endpointUrl;
    private final ModelQuotaRegistry quotaRegistry;
    private final LongSupplier clockMs;

    @Autowired
    public GroqClient(ObjectMapper objectMapper, AppProperties props, ModelQuotaRegistry quotaRegistry) {
        this(
                objectMapper,
                props.groq() != null && props.groq().apiKey() != null ? props.groq().apiKey().trim() : "",
                props.groq() != null && props.groq().model() != null && !props.groq().model().isBlank()
                        ? props.groq().model().trim() : DEFAULT_MODEL,
                props.groq() != null && props.groq().baseUrl() != null && !props.groq().baseUrl().isBlank()
                        ? props.groq().baseUrl().trim() : DEFAULT_BASE_URL,
                quotaRegistry,
                System::currentTimeMillis
        );
    }

    GroqClient(ObjectMapper objectMapper, String apiKey, String model, String endpointUrl) {
        this(objectMapper, apiKey, model, endpointUrl, null, System::currentTimeMillis);
    }

    public GroqClient(ObjectMapper objectMapper,
                      String apiKey,
                      String model,
                      String endpointUrl,
                      ModelQuotaRegistry quotaRegistry,
                      LongSupplier clockMs) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? DEFAULT_MODEL : model.trim();
        this.endpointUrl = endpointUrl == null || endpointUrl.isBlank() ? DEFAULT_BASE_URL : endpointUrl.trim();
        this.quotaRegistry = quotaRegistry;
        this.clockMs = clockMs != null ? clockMs : System::currentTimeMillis;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        if (this.quotaRegistry != null && !this.apiKey.isBlank()) {
            this.quotaRegistry.register(PROVIDER_NAME, this.model);
        }
    }

    GroqClient withModel(String overrideModel) {
        if (overrideModel == null || overrideModel.isBlank() || overrideModel.trim().equals(this.model)) {
            return this;
        }
        return new GroqClient(objectMapper, apiKey, overrideModel.trim(), endpointUrl, quotaRegistry, clockMs);
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return generate(systemInstruction, userPrompt, timeout, 0.0, true, JSON_MAX_TOKENS);
    }

    @Override
    public String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return generate(systemInstruction, userPrompt, timeout, 0.3, false, TEXT_MAX_TOKENS);
    }

    private String generate(String systemInstruction, String userPrompt, Duration timeout,
                            double temperature, boolean jsonMode, int maxTokens) throws Exception {
        if (!isConfigured()) {
            throw new IllegalStateException("GROQ_API_KEY is not configured");
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("model", model);
        payload.put("temperature", temperature);
        payload.put("max_tokens", maxTokens);
        payload.put("reasoning_effort", "low");
        payload.put("messages", List.of(
                Map.of("role", "system", "content", systemInstruction),
                Map.of("role", "user", "content", userPrompt)
        ));
        if (jsonMode) {
            payload.put("response_format", Map.of("type", "json_object"));
        }

        String body = objectMapper.writeValueAsString(payload);
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpointUrl))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        long nowMs = clockMs.getAsLong();
        long resetDelayMs = updateQuotaFromHeaders(response.headers(), nowMs);

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String apiStatus = "UNKNOWN";
            String rawBody = response.body() == null ? "" : response.body();
            String reason = rawBody.replaceAll("[\\r\\n]+", " ").trim();
            try {
                JsonNode errNode = objectMapper.readTree(rawBody).path("error");
                if (!errNode.isMissingNode()) {
                    apiStatus = errNode.path("code").asText(errNode.path("type").asText(apiStatus));
                    reason = errNode.path("message").asText(reason);
                }
            } catch (Exception ignored) {
                // Keep raw body snippet when error body is not JSON
            }
            if (reason.length() > 240) {
                reason = reason.substring(0, 240) + "...";
            }

            if (response.statusCode() == 429) {
                String limitType = RateLimitParser.parseLimitType(reason + " " + rawBody);
                Optional<String> tryAgainText = RateLimitParser.extractTryAgainText(reason + " " + rawBody);
                long cooldownMs = RateLimitParser.computeCooldownMs(reason + " " + rawBody, limitType, resetDelayMs);
                Instant clearsAt = Instant.ofEpochMilli(nowMs + cooldownMs);
                log.warn("Groq API 429 status=429 apiStatus={} model={} limit={} cooldownMs={} clearsAt={} reason={}",
                        apiStatus, model, limitType, cooldownMs, clearsAt, reason);
                throw new LlmRateLimitException(
                        "Groq HTTP 429 (" + limitType + "/" + apiStatus + "): " + reason,
                        PROVIDER_NAME,
                        model,
                        429,
                        limitType,
                        cooldownMs,
                        tryAgainText.orElse(null)
                );
            }

            log.warn("Groq API error status={} apiStatus={} model={} reason={}",
                    response.statusCode(), apiStatus, model, reason);
            throw new RuntimeException("Groq HTTP " + response.statusCode() + " (" + apiStatus + "): " + reason);
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode choice = root.path("choices").path(0);
        String finishReason = choice.path("finish_reason").asText("unknown");
        JsonNode reasoningTokensNode = root.path("usage").path("completion_tokens_details").path("reasoning_tokens");
        String reasoningTokens = reasoningTokensNode.isMissingNode() || reasoningTokensNode.isNull()
                ? "unknown"
                : reasoningTokensNode.asText();

        // Explicitly ignore any message.reasoning / message.reasoning_content field — use only visible content.
        JsonNode contentNode = choice.path("message").path("content");
        String rawContent = contentNode.isMissingNode() || contentNode.isNull() ? "" : contentNode.asText("");
        String cleaned = stripThinkBlocksAndFences(rawContent);

        if ("length".equalsIgnoreCase(finishReason) || cleaned.isBlank()) {
            log.warn("Groq incomplete/empty response model={} finish_reason={} reasoning_tokens={}",
                    model, finishReason, reasoningTokens);
            throw new RuntimeException("Groq incomplete response (finish_reason=" + finishReason
                    + ", reasoning_tokens=" + reasoningTokens + ")");
        }
        return cleaned;
    }

    private long updateQuotaFromHeaders(HttpHeaders headers, long nowMs) {
        OptionalInt remaining = RateLimitParser.parseHeaderInt(headers, HEADER_REMAINING_REQUESTS);
        OptionalInt limit = RateLimitParser.parseHeaderInt(headers, HEADER_LIMIT_REQUESTS);
        OptionalLong resetDelay = RateLimitParser.parseResetDelayMs(headers, HEADER_RESET_REQUESTS);

        if (quotaRegistry != null && (remaining.isPresent() || limit.isPresent() || resetDelay.isPresent())) {
            quotaRegistry.updateFromHeaders(
                    PROVIDER_NAME,
                    model,
                    remaining.isPresent() ? remaining.getAsInt() : null,
                    limit.isPresent() ? limit.getAsInt() : null,
                    resetDelay.isPresent() ? resetDelay.getAsLong() : null,
                    nowMs
            );
        }
        return resetDelay.isPresent() ? resetDelay.getAsLong() : 0L;
    }

    static String stripThinkBlocksAndFences(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String withoutThink = THINK_BLOCK_PATTERN.matcher(text).replaceAll("");
        withoutThink = UNCLOSED_THINK_PATTERN.matcher(withoutThink).replaceAll("");
        String trimmed = withoutThink.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }
}
