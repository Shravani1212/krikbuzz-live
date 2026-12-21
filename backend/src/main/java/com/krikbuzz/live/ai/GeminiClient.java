package com.krikbuzz.live.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.config.AppProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class GeminiClient {

    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;

    public GeminiClient(ObjectMapper objectMapper, AppProperties props) {
        this.objectMapper = objectMapper;
        this.apiKey = props.gemini() != null && props.gemini().apiKey() != null
                ? props.gemini().apiKey().trim()
                : "";
        this.model = props.gemini() != null && props.gemini().model() != null && !props.gemini().model().isBlank()
                ? props.gemini().model().trim()
                : "gemini-2.0-flash";
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    /**
     * Calls Gemini generateContent requesting strict JSON output within the given timeout.
     * Returns the extracted text payload (expected to be JSON).
     */
    public String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return generate(systemInstruction, userPrompt, timeout, 0.0, "application/json");
    }

    public String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return generate(systemInstruction, userPrompt, timeout, 0.3, null);
    }

    private String generate(String systemInstruction, String userPrompt, Duration timeout,
                            double temperature, String responseMimeType) throws Exception {
        if (!isConfigured()) {
            throw new IllegalStateException("GEMINI_API_KEY is not configured");
        }
        java.util.Map<String, Object> genConfig = new java.util.HashMap<>();
        genConfig.put("temperature", temperature);
        if (responseMimeType != null) {
            genConfig.put("responseMimeType", responseMimeType);
        }
        Map<String, Object> payload = Map.of(
                "systemInstruction", Map.of(
                        "parts", List.of(Map.of("text", systemInstruction))
                ),
                "contents", List.of(Map.of(
                        "role", "user",
                        "parts", List.of(Map.of("text", userPrompt))
                )),
                "generationConfig", genConfig
        );
        String body = objectMapper.writeValueAsString(payload);
        URI uri = URI.create(BASE_URL + model + ":generateContent");
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new RuntimeException("Gemini HTTP " + response.statusCode());
        }
        JsonNode root = objectMapper.readTree(response.body());
        JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        if (textNode.isMissingNode() || textNode.asText().isBlank()) {
            throw new RuntimeException("Gemini returned empty candidate text");
        }
        return textNode.asText();
    }
}
