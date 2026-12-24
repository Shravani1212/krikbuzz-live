package com.krikbuzz.live.ai.quota;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class GeminiRateLimiterTest {

    @Test
    void reservesPriorityTokensForHighPriorityAndRefillsOverTime() {
        AtomicLong clock = new AtomicLong(0L);
        // maxRpm=4, reserved=2 -> LOW can only use down to 2 remaining tokens; HIGH can use all 4.
        GeminiRateLimiter limiter = new GeminiRateLimiter(4, 2, clock::get);

        assertTrue(limiter.tryAcquire(GeminiRateLimiter.Priority.LOW));  // 4 -> 3
        assertTrue(limiter.tryAcquire(GeminiRateLimiter.Priority.LOW));  // 3 -> 2
        assertFalse(limiter.tryAcquire(GeminiRateLimiter.Priority.LOW)); // blocked at reserve=2

        // HIGH priority can still consume the 2 reserved tokens
        assertTrue(limiter.tryAcquire(GeminiRateLimiter.Priority.HIGH)); // 2 -> 1
        assertTrue(limiter.tryAcquire(GeminiRateLimiter.Priority.HIGH)); // 1 -> 0
        assertFalse(limiter.tryAcquire(GeminiRateLimiter.Priority.HIGH));

        // 15s at 4 rpm refills 1 token -> HIGH allowed, LOW still blocked (1 < 1+2)
        clock.addAndGet(15_000L);
        assertFalse(limiter.tryAcquire(GeminiRateLimiter.Priority.LOW));
        assertTrue(limiter.tryAcquire(GeminiRateLimiter.Priority.HIGH));

        // 60s refills to full capacity=4
        clock.addAndGet(60_000L);
        assertTrue(limiter.tryAcquire(GeminiRateLimiter.Priority.LOW));
    }
}
