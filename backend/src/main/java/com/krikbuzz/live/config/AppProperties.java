package com.krikbuzz.live.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Database database,
        Security security,
        Cors cors,
        Gemini gemini,
        Simulator simulator,
        WebSocket websocket
) {
    public AppProperties {
        if (websocket == null) {
            websocket = new WebSocket(5000, 65536, 500, 500, 25000L);
        }
    }
    public record Database(
            String url,
            String username,
            String password,
            int maxPoolSize,
            int minIdle,
            long connectionTimeoutMs,
            long idleTimeoutMs,
            long maxLifetimeMs,
            long leakDetectionThresholdMs
    ) {
        @ConstructorBinding
        public Database {
            if (maxPoolSize <= 0) maxPoolSize = 15;
            if (minIdle < 0) minIdle = Math.min(5, maxPoolSize);
            if (minIdle > maxPoolSize) minIdle = maxPoolSize;
            if (connectionTimeoutMs <= 0) connectionTimeoutMs = 5000L;
            if (idleTimeoutMs <= 0) idleTimeoutMs = 300000L;
            if (maxLifetimeMs <= 0) maxLifetimeMs = 1200000L;
            if (leakDetectionThresholdMs < 0) leakDetectionThresholdMs = 0L;
        }

        public Database(String url, String username, String password, int maxPoolSize) {
            this(url, username, password, maxPoolSize, Math.min(5, maxPoolSize),
                    5000L, 300000L, 1200000L, 10000L);
        }
    }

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

    public record WebSocket(
            int sendTimeLimitMs,
            int sendBufferSizeBytes,
            int replayCacheSize,
            int maxSessionBufferSize,
            long pingIntervalMs
    ) {
        public WebSocket {
            if (sendTimeLimitMs <= 0) sendTimeLimitMs = 5000;
            if (sendBufferSizeBytes <= 0) sendBufferSizeBytes = 65536;
            if (replayCacheSize <= 0) replayCacheSize = 500;
            if (maxSessionBufferSize <= 0) maxSessionBufferSize = 500;
            if (pingIntervalMs <= 0) pingIntervalMs = 25000L;
        }
    }
}
