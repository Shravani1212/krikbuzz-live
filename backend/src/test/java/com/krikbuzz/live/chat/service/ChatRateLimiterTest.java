package com.krikbuzz.live.chat.service;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class ChatRateLimiterTest {

    @Test
    void allowsFiveMessagesPerRollingTenSecondsAndReturnsRetryAfter() {
        AtomicLong clock = new AtomicLong(100_000L);
        ChatRateLimiter limiter = new ChatRateLimiter(clock::get);
        UUID user = UUID.randomUUID();

        for (int i = 0; i < 5; i++) {
            ChatRateLimiter.RateLimitResult res = limiter.tryAcquire(user);
            assertTrue(res.allowed(), "Message " + (i + 1) + " should be allowed");
            clock.addAndGet(1_000L); // t = 100s, 101s, 102s, 103s, 104s (next call at 105s)
        }

        // 6th message at t = 105s -> oldest was 100s, expires at 110s -> Retry-After = 5s
        ChatRateLimiter.RateLimitResult blocked = limiter.tryAcquire(user);
        assertFalse(blocked.allowed());
        assertEquals(5, blocked.retryAfterSeconds());

        // Another user has an independent window
        UUID otherUser = UUID.randomUUID();
        assertTrue(limiter.tryAcquire(otherUser).allowed());

        // Advance to t = 110.001s -> oldest (100s) expired, 6th succeeds
        clock.set(110_001L);
        assertTrue(limiter.tryAcquire(user).allowed());
    }
}
