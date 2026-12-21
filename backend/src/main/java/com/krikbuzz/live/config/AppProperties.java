package com.krikbuzz.live.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        String databaseUrl,
        String databaseUsername,
        String databasePassword,
        String jwtSecret,
        long jwtExpirationSeconds,
        String adminEmail,
        String adminPassword,
        String corsOrigins,
        String geminiApiKey,
        String geminiModel,
        long ballIntervalMs,
        int oversPerInnings,
        boolean simulatorEnabled
) {
    public List<String> allowedOrigins() {
        if (corsOrigins == null || corsOrigins.isBlank()) {
            return List.of("http://localhost:5173");
        }
        return Arrays.stream(corsOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
