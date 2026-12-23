package com.krikbuzz.live.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Limits concurrent database replay/history reads so cold replays can never exhaust
 * the shared HikariCP pool and starve /api/matches, auth, predictions, chat, or the simulator.
 */
@Component
public class ReplayConnectionGuard {

    private static final Logger log = LoggerFactory.getLogger(ReplayConnectionGuard.class);
    private static final long WARN_WAIT_MS = 200L;

    private final Semaphore semaphore;
    private final int maxPermits;
    private final long waitTimeoutMs;

    @Autowired
    public ReplayConnectionGuard(AppProperties props) {
        this(
                props.database() != null ? props.database().replayMaxConcurrency() : 4,
                props.database() != null ? props.database().replayWaitTimeoutMs() : 2000L
        );
    }

    public ReplayConnectionGuard(int maxPermits, long waitTimeoutMs) {
        this.maxPermits = Math.max(1, maxPermits);
        this.waitTimeoutMs = Math.max(1L, waitTimeoutMs);
        this.semaphore = new Semaphore(this.maxPermits, true);
        log.info("Configured ReplayConnectionGuard maxPermits={} waitTimeoutMs={}",
                this.maxPermits, this.waitTimeoutMs);
    }

    /**
     * Attempts to reserve a replay DB permit, logging a warning if wait exceeds 200 ms.
     *
     * @return true if a permit was acquired (caller MUST release in finally), false on saturation/interruption.
     */
    public boolean tryAcquire(String label) {
        long startNanos = System.nanoTime();
        boolean acquired = false;
        try {
            acquired = semaphore.tryAcquire(waitTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Replay guard interrupted for {} after {}ms", label, elapsedMs(startNanos));
            return false;
        }
        long waitMs = elapsedMs(startNanos);
        if (waitMs > WARN_WAIT_MS) {
            log.warn("Replay pool wait exceeded {}ms: label={} waitMs={} acquired={} available={}/{}",
                    WARN_WAIT_MS, label, waitMs, acquired, semaphore.availablePermits(), maxPermits);
        }
        return acquired;
    }

    public void release() {
        semaphore.release();
    }

    public int maxPermits() {
        return maxPermits;
    }

    public int availablePermits() {
        return semaphore.availablePermits();
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }
}
