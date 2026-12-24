package com.krikbuzz.live.chat.service;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * In-memory per-user sliding-window rate limiter: max 5 messages per rolling 10 seconds.
 */
@Component
public class ChatRateLimiter {

    public static final int MAX_MESSAGES = 5;
    public static final long WINDOW_MS = 10_000L;

    private final ConcurrentHashMap<UUID, ArrayDeque<Long>> windows = new ConcurrentHashMap<>();
    private final LongSupplier clockMs;

    public ChatRateLimiter() {
        this(System::currentTimeMillis);
    }

    ChatRateLimiter(LongSupplier clockMs) {
        this.clockMs = clockMs;
    }

    /**
     * Checks and records a chat attempt for the given user.
     * Returns allowed=true if under the limit, or allowed=false with retryAfterSeconds >= 1.
     */
    public RateLimitResult tryAcquire(UUID userId) {
        long now = clockMs.getAsLong();
        ArrayDeque<Long> timestamps = windows.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            long cutoff = now - WINDOW_MS;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_MESSAGES) {
                long oldest = timestamps.peekFirst();
                long waitMs = Math.max(1L, (oldest + WINDOW_MS) - now);
                int retryAfterSeconds = (int) Math.ceil(waitMs / 1000.0);
                return new RateLimitResult(false, Math.max(1, retryAfterSeconds));
            }
            timestamps.addLast(now);
            return new RateLimitResult(true, 0);
        }
    }

    public record RateLimitResult(boolean allowed, int retryAfterSeconds) {}
}
