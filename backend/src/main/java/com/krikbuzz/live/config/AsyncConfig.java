package com.krikbuzz.live.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class AsyncConfig {

    /**
     * Java 21 virtual-thread executor used for per-session async WebSocket sends
     * so a slow client never stalls fan-out to healthy clients.
     */
    @Bean(name = "wsSendExecutor", destroyMethod = "close")
    public ExecutorService wsSendExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    /**
     * Bounded off-path executor for prediction scoring & leaderboard broadcasts.
     * Kept separate so scoring never delays the ball simulator or broadcast path.
     */
    @Bean(name = "scoringExecutor", destroyMethod = "shutdown")
    public ExecutorService scoringExecutor() {
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "scoring-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        return new ThreadPoolExecutor(
                1,
                2,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(100),
                tf,
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    /**
     * Bounded off-path executor for async AI/template commentary generation.
     * Drops to template fallback immediately on queue saturation.
     */
    @Bean(name = "commentaryExecutor", destroyMethod = "shutdown")
    public ExecutorService commentaryExecutor(AppProperties props) {
        int capacity = props.commentary() != null ? props.commentary().queueCapacity() : 64;
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "commentary-" + counter.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        return new ThreadPoolExecutor(
                1,
                2,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(capacity),
                tf,
                new ThreadPoolExecutor.AbortPolicy()
        );
    }
}
