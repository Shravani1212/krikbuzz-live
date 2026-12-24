package com.krikbuzz.live.simulator.service;

import com.krikbuzz.live.config.AppProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Component
@Order(2)
public class SimulatorScheduler implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SimulatorScheduler.class);

    private final BallSimulator ballSimulator;
    private final BallRetentionService ballRetentionService;
    private final AppProperties props;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "demo-simulator");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean running = false;
    private long nextTickNanos = 0L;

    public SimulatorScheduler(BallSimulator ballSimulator,
                              BallRetentionService ballRetentionService,
                              AppProperties props) {
        this.ballSimulator = ballSimulator;
        this.ballRetentionService = ballRetentionService;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Simulator sim = props.simulator();
        ballSimulator.initCounterFromDb(sim.demoMatch().id());
        try {
            ballRetentionService.pruneMatchIfEnabled(sim.demoMatch().id());
        } catch (Exception ex) {
            log.warn("Startup ball retention pruning failed: {}", ex.getMessage());
        }
        if (!sim.enabled()) {
            log.info("Demo simulator disabled via app.simulator.enabled=false");
            return;
        }
        running = true;
        long initialDelayMs = Math.max(0L, sim.initialDelayMs());
        long intervalMs = Math.max(100L, sim.ballIntervalMs());
        nextTickNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(initialDelayMs);
        log.info("Starting drift-free demo simulator intervalMs={} initialDelayMs={}", intervalMs, initialDelayMs);
        scheduleNext(initialDelayMs);
    }

    private void scheduleNext(long delayMs) {
        if (!running) {
            return;
        }
        executor.schedule(this::tickAndReschedule, Math.max(0L, delayMs), TimeUnit.MILLISECONDS);
    }

    private void tickAndReschedule() {
        if (!running) {
            return;
        }
        AppProperties.Simulator sim = props.simulator();
        long intervalNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(100L, sim.ballIntervalMs()));
        try {
            ballSimulator.step(sim.demoMatch().id());
        } catch (Exception ex) {
            log.error("Demo simulator tick failed", ex);
        }

        // Fixed-rate drift-free scheduling with catch-up protection (no burst storm after a slow step).
        nextTickNanos += intervalNanos;
        long nowNanos = System.nanoTime();
        if (nowNanos >= nextTickNanos) {
            long behindNanos = nowNanos - nextTickNanos;
            long skippedTicks = (behindNanos / intervalNanos) + 1;
            nextTickNanos += skippedTicks * intervalNanos;
            log.warn("Demo simulator fell behind by {}ms; skipped {} tick(s) to avoid burst",
                    TimeUnit.NANOSECONDS.toMillis(behindNanos), skippedTicks);
        }
        long delayMs = TimeUnit.NANOSECONDS.toMillis(Math.max(0L, nextTickNanos - nowNanos));
        scheduleNext(delayMs);
    }

    @PreDestroy
    public void shutdown() {
        running = false;
        executor.shutdownNow();
    }
}
