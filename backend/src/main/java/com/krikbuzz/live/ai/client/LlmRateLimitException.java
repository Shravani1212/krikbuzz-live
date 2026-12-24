package com.krikbuzz.live.ai.client;

/**
 * Thrown by LLM clients when HTTP 429 is returned, carrying parsed limit metadata (RPD/RPM)
 * and the exact cooldown duration to apply to that provider/model.
 */
public class LlmRateLimitException extends RuntimeException {

    private final String provider;
    private final String model;
    private final int statusCode;
    private final String limitType;
    private final long cooldownMs;
    private final String retryAfterText;

    public LlmRateLimitException(String message,
                                 String provider,
                                 String model,
                                 int statusCode,
                                 String limitType,
                                 long cooldownMs,
                                 String retryAfterText) {
        super(message);
        this.provider = provider;
        this.model = model;
        this.statusCode = statusCode;
        this.limitType = limitType == null ? "RATE_LIMIT" : limitType;
        this.cooldownMs = Math.max(1_000L, cooldownMs);
        this.retryAfterText = retryAfterText;
    }

    public String provider() { return provider; }
    public String model() { return model; }
    public int statusCode() { return statusCode; }
    public String limitType() { return limitType; }
    public long cooldownMs() { return cooldownMs; }
    public String retryAfterText() { return retryAfterText; }
}
