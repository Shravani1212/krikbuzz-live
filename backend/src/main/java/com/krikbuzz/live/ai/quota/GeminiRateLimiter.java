package com.krikbuzz.live.ai.quota;

import com.krikbuzz.live.config.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.function.LongSupplier;

/**
 * Shared token-bucket rate limiter across Gemini features (max-rpm from application.yml).
 * HIGH priority (moderation, Ask) may consume any available token.
 * LOW priority (commentary) may only consume tokens above the reserved priority headroom.
 */
@Component
public class GeminiRateLimiter {

    public enum Priority {
        HIGH,
        LOW
    }

    private final int maxRpm;
    private final double refillPerMs;
    private final int reservedForPriority;
    private final LongSupplier clockMs;

    private double tokens;
    private long lastRefillMs;

    @Autowired
    public GeminiRateLimiter(AppProperties props) {
        this(
                props.gemini() != null ? props.gemini().maxRpm() : 10,
                props.commentary() != null ? props.commentary().reservedPriorityTokens() : 2,
                System::currentTimeMillis
        );
    }

    public GeminiRateLimiter(int maxRpm, int reservedForPriority, LongSupplier clockMs) {
        this.maxRpm = Math.max(1, maxRpm);
        this.refillPerMs = this.maxRpm / 60_000.0;
        this.reservedForPriority = Math.max(0, Math.min(reservedForPriority, this.maxRpm - 1));
        this.clockMs = clockMs;
        this.tokens = this.maxRpm;
        this.lastRefillMs = clockMs.getAsLong();
    }

    public synchronized boolean tryAcquire(Priority priority) {
        refill();
        double minRequired = priority == Priority.HIGH ? 1.0 : (1.0 + reservedForPriority);
        if (tokens >= minRequired) {
            tokens -= 1.0;
            return true;
        }
        return false;
    }

    public synchronized double availableTokens() {
        refill();
        return tokens;
    }

    public int maxRpm() {
        return maxRpm;
    }

    private void refill() {
        long now = clockMs.getAsLong();
        if (now <= lastRefillMs) {
            return;
        }
        double added = (now - lastRefillMs) * refillPerMs;
        tokens = Math.min(maxRpm, tokens + added);
        lastRefillMs = now;
    }
}
