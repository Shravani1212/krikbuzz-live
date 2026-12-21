package com.krikbuzz.live.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Database database,
        Security security,
        Cors cors,
        Gemini gemini,
        Simulator simulator
) {
    public record Database(
            String url,
            String username,
            String password,
            int maxPoolSize
    ) {}

    public record Security(
            String jwtSecret,
            long jwtExpirationSeconds,
            String adminEmail,
            String adminPassword
    ) {}

    public record Cors(String allowedOrigins) {
        public List<String> originList() {
            if (allowedOrigins == null || allowedOrigins.isBlank()) {
                return List.of();
            }
            return Arrays.stream(allowedOrigins.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }

    public record Gemini(
            String apiKey,
            String model
    ) {}

    public record Simulator(
            boolean enabled,
            long ballIntervalMs,
            long initialDelayMs,
            int oversPerInnings,
            DemoMatch demoMatch
    ) {
        public record DemoMatch(
                String id,
                String title,
                String teamA,
                String teamB
        ) {}
    }
}
