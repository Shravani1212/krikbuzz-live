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
        WebSocket websocket,
        Commentary commentary,
        Retention retention,
        Redis redis,
        Llm llm,
        Groq groq
) {
    @ConstructorBinding
    public AppProperties {
        if (websocket == null) {
            websocket = new WebSocket(5000, 65536, 500, 500, 500, 25000L);
        }
        if (commentary == null) {
            commentary = new Commentary(4, 10000L, 64, 2);
        }
        if (retention == null) {
            retention = new Retention(0, 1000);
        }
        if (redis == null) {
            redis = new Redis(false, "redis://localhost:6379", "krikbuzz:match:");
        }
        if (llm == null) {
            llm = new Llm("groq", true);
        }
        if (groq == null) {
            groq = new Groq("", "openai/gpt-oss-20b", "https://api.groq.com/openai/v1/chat/completions");
        }
    }

    public AppProperties(Database database, Security security, Cors cors,
                         Gemini gemini, Simulator simulator, WebSocket websocket,
                         Commentary commentary, Retention retention, Redis redis) {
        this(database, security, cors, gemini, simulator, websocket, commentary, retention, redis,
                new Llm("groq", true), new Groq("", "openai/gpt-oss-20b", "https://api.groq.com/openai/v1/chat/completions"));
    }

    public AppProperties(Database database, Security security, Cors cors,
                         Gemini gemini, Simulator simulator, WebSocket websocket,
                         Commentary commentary, Retention retention) {
        this(database, security, cors, gemini, simulator, websocket, commentary, retention,
                new Redis(false, "redis://localhost:6379", "krikbuzz:match:"));
    }

    public AppProperties(Database database, Security security, Cors cors,
                         Gemini gemini, Simulator simulator, WebSocket websocket,
                         Commentary commentary) {
        this(database, security, cors, gemini, simulator, websocket, commentary,
                new Retention(0, 1000), new Redis(false, "redis://localhost:6379", "krikbuzz:match:"));
    }

    public AppProperties(Database database, Security security, Cors cors,
                         Gemini gemini, Simulator simulator, WebSocket websocket) {
        this(database, security, cors, gemini, simulator, websocket,
                new Commentary(4, 10000L, 64, 2), new Retention(0, 1000),
                new Redis(false, "redis://localhost:6379", "krikbuzz:match:"));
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
            long leakDetectionThresholdMs,
            int replayMaxConcurrency,
            long replayWaitTimeoutMs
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
            if (replayMaxConcurrency <= 0) replayMaxConcurrency = Math.min(4, Math.max(1, maxPoolSize - 1));
            if (replayMaxConcurrency >= maxPoolSize) replayMaxConcurrency = Math.max(1, maxPoolSize - 1);
            if (replayWaitTimeoutMs <= 0) replayWaitTimeoutMs = 2000L;
        }

        public Database(String url, String username, String password,
                        int maxPoolSize, int minIdle, long connectionTimeoutMs,
                        long idleTimeoutMs, long maxLifetimeMs, long leakDetectionThresholdMs) {
            this(url, username, password, maxPoolSize, minIdle, connectionTimeoutMs,
                    idleTimeoutMs, maxLifetimeMs, leakDetectionThresholdMs,
                    Math.min(4, Math.max(1, (maxPoolSize > 0 ? maxPoolSize : 15) - 1)), 2000L);
        }

        public Database(String url, String username, String password, int maxPoolSize) {
            this(url, username, password, maxPoolSize, Math.min(5, maxPoolSize),
                    5000L, 300000L, 1200000L, 10000L,
                    Math.min(4, Math.max(1, (maxPoolSize > 0 ? maxPoolSize : 15) - 1)), 2000L);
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
                    .map(s -> s.replaceAll("/+$", ""))
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }

    public record Gemini(
            String apiKey,
            String model,
            int maxRpm
    ) {
        @ConstructorBinding
        public Gemini {
            if (maxRpm <= 0) maxRpm = 10;
        }

        public Gemini(String apiKey, String model) {
            this(apiKey, model, 10);
        }
    }

    public record Commentary(
            int aiEveryN,
            long maxAgeMs,
            int queueCapacity,
            int reservedPriorityTokens
    ) {
        public Commentary {
            if (aiEveryN < 0) aiEveryN = 4;
            if (maxAgeMs <= 0) maxAgeMs = 10000L;
            if (queueCapacity <= 0) queueCapacity = 64;
            if (reservedPriorityTokens < 0) reservedPriorityTokens = 2;
        }
    }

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
            int replayPageSize,
            int maxSessionBufferSize,
            long pingIntervalMs
    ) {
        @ConstructorBinding
        public WebSocket {
            if (sendTimeLimitMs <= 0) sendTimeLimitMs = 5000;
            if (sendBufferSizeBytes <= 0) sendBufferSizeBytes = 65536;
            if (replayCacheSize <= 0) replayCacheSize = 500;
            if (replayPageSize <= 0) replayPageSize = 500;
            if (maxSessionBufferSize <= 0) maxSessionBufferSize = 500;
            if (pingIntervalMs <= 0) pingIntervalMs = 25000L;
        }

        public WebSocket(int sendTimeLimitMs, int sendBufferSizeBytes,
                         int replayCacheSize, int maxSessionBufferSize, long pingIntervalMs) {
            this(sendTimeLimitMs, sendBufferSizeBytes, replayCacheSize, 500, maxSessionBufferSize, pingIntervalMs);
        }
    }

    public record Retention(
            int keepGames,
            int pruneBatchSize
    ) {
        @ConstructorBinding
        public Retention {
            if (keepGames < 0) keepGames = 0;
            if (pruneBatchSize <= 0) pruneBatchSize = 1000;
        }
    }

    public record Redis(
            boolean enabled,
            String url,
            String channelPrefix
    ) {
        @ConstructorBinding
        public Redis {
            if (url == null || url.isBlank()) url = "redis://localhost:6379";
            if (channelPrefix == null || channelPrefix.isBlank()) channelPrefix = "krikbuzz:match:";
        }
    }

    public record Llm(
            String provider,
            boolean fallbackEnabled,
            boolean startupCheckEnabled,
            int startupCheckDelaySeconds,
            int startupCheckTimeoutSeconds,
            int commentaryDailyMax,
            int summaryDailyMax,
            LlmBudgetConfig budget
    ) {
        @ConstructorBinding
        public Llm {
            if (provider == null || provider.isBlank()) provider = "groq";
            if (startupCheckDelaySeconds < 0) startupCheckDelaySeconds = 45;
            if (startupCheckTimeoutSeconds <= 0) startupCheckTimeoutSeconds = 10;
            if (commentaryDailyMax < 0) commentaryDailyMax = 25;
            if (summaryDailyMax < 0) summaryDailyMax = 6;
            if (budget == null) budget = new LlmBudgetConfig(9, 5, 4);
        }

        public Llm(String provider, boolean fallbackEnabled, boolean startupCheckEnabled,
                   int startupCheckDelaySeconds, int startupCheckTimeoutSeconds, LlmBudgetConfig budget) {
            this(provider, fallbackEnabled, startupCheckEnabled, startupCheckDelaySeconds,
                    startupCheckTimeoutSeconds, 25, 6, budget);
        }

        public Llm(String provider, boolean fallbackEnabled) {
            this(provider, fallbackEnabled, true, 45, 10, 25, 6, new LlmBudgetConfig(9, 5, 4));
        }

        public Llm(String provider) {
            this(provider, true, true, 45, 10, 25, 6, new LlmBudgetConfig(9, 5, 4));
        }
    }

    public record LlmBudgetConfig(
            int totalPerMinute,
            int reservedForPriority,
            int commentaryMaxPerMinute
    ) {
        @ConstructorBinding
        public LlmBudgetConfig {
            if (totalPerMinute <= 0) totalPerMinute = 9;
            if (reservedForPriority < 0) reservedForPriority = 5;
            if (commentaryMaxPerMinute < 0) commentaryMaxPerMinute = 4;
        }
    }

    public record Groq(
            String apiKey,
            String model,
            String baseUrl,
            String modelCommentary,
            String modelModeration,
            String modelAsk,
            String modelSummary
    ) {
        @ConstructorBinding
        public Groq {
            if (model == null || model.isBlank()) model = "openai/gpt-oss-20b";
            if (baseUrl == null || baseUrl.isBlank()) baseUrl = "https://api.groq.com/openai/v1/chat/completions";
            if (modelCommentary == null || modelCommentary.isBlank()) modelCommentary = model;
            if (modelModeration == null || modelModeration.isBlank()) modelModeration = model;
            if (modelAsk == null || modelAsk.isBlank()) modelAsk = model;
            if (modelSummary == null || modelSummary.isBlank()) modelSummary = model;
        }

        public Groq(String apiKey, String model, String baseUrl) {
            this(apiKey, model, baseUrl, model, model, model, model);
        }
    }
}
