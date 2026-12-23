package com.krikbuzz.live.ai;

import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * Shared rolling-60s LLM call budget across all AI features.
 * Default: 9 calls/min total.
 * - Moderation and Ask share a reserved pool of at least 5 calls/min.
 * - Commentary is capped at 4 calls/min and cannot consume tokens reserved for moderation/Ask.
 * - Summary uses leftover budget above the reserved priority headroom.
 */
@Component
public class LlmBudget {

    public enum Category {
        MODERATION,
        ASK,
        COMMENTARY,
        SUMMARY
    }

    public record Snapshot(int moderation, int ask, int commentary, int summary, int remaining) {
        public int totalUsed() {
            return moderation + ask + commentary + summary;
        }
    }

    private record Entry(long timestampMs, Category category) {}

    static final long WINDOW_MS = 60_000L;
    static final int DEFAULT_TOTAL_PER_MINUTE = 9;
    static final int DEFAULT_RESERVED_FOR_PRIORITY = 5;
    static final int DEFAULT_COMMENTARY_MAX_PER_MINUTE = 4;

    private static final Logger log = LoggerFactory.getLogger(LlmBudget.class);

    private final int totalPerMinute;
    private final int reservedForPriority;
    private final int commentaryMaxPerMinute;
    private final LongSupplier clockMs;
    private final Deque<Entry> window = new ArrayDeque<>();

    @Autowired
    public LlmBudget(AppProperties props) {
        this(
                props.llm() != null && props.llm().budget() != null
                        ? props.llm().budget().totalPerMinute() : DEFAULT_TOTAL_PER_MINUTE,
                props.llm() != null && props.llm().budget() != null
                        ? props.llm().budget().reservedForPriority() : DEFAULT_RESERVED_FOR_PRIORITY,
                props.llm() != null && props.llm().budget() != null
                        ? props.llm().budget().commentaryMaxPerMinute() : DEFAULT_COMMENTARY_MAX_PER_MINUTE,
                System::currentTimeMillis
        );
    }

    public LlmBudget(int totalPerMinute,
                     int reservedForPriority,
                     int commentaryMaxPerMinute,
                     LongSupplier clockMs) {
        this.totalPerMinute = Math.max(1, totalPerMinute);
        this.reservedForPriority = Math.max(0, Math.min(reservedForPriority, this.totalPerMinute));
        this.commentaryMaxPerMinute = Math.max(0, Math.min(commentaryMaxPerMinute, this.totalPerMinute));
        this.clockMs = clockMs;
    }

    public synchronized boolean tryAcquire(Category category) {
        long now = clockMs.getAsLong();
        prune(now);

        int moderation = 0;
        int ask = 0;
        int commentary = 0;
        int summary = 0;
        for (Entry e : window) {
            switch (e.category) {
                case MODERATION -> moderation++;
                case ASK -> ask++;
                case COMMENTARY -> commentary++;
                case SUMMARY -> summary++;
            }
        }
        int totalUsed = moderation + ask + commentary + summary;
        if (totalUsed >= totalPerMinute) {
            return false;
        }

        if (category == Category.COMMENTARY || category == Category.SUMMARY) {
            int priorityUsed = moderation + ask;
            int reservedStillNeeded = Math.max(0, reservedForPriority - priorityUsed);
            int availableForNonPriority = totalPerMinute - totalUsed - reservedStillNeeded;
            if (availableForNonPriority <= 0) {
                return false;
            }
            if (category == Category.COMMENTARY && commentary >= commentaryMaxPerMinute) {
                return false;
            }
        }

        window.addLast(new Entry(now, category));
        return true;
    }

    public synchronized Snapshot snapshot() {
        prune(clockMs.getAsLong());
        int moderation = 0;
        int ask = 0;
        int commentary = 0;
        int summary = 0;
        for (Entry e : window) {
            switch (e.category) {
                case MODERATION -> moderation++;
                case ASK -> ask++;
                case COMMENTARY -> commentary++;
                case SUMMARY -> summary++;
            }
        }
        int totalUsed = moderation + ask + commentary + summary;
        int remaining = Math.max(0, totalPerMinute - totalUsed);
        return new Snapshot(moderation, ask, commentary, summary, remaining);
    }

    @Scheduled(fixedRate = 60_000L, initialDelay = 60_000L)
    public void logLastMinuteUsage() {
        Snapshot s = snapshot();
        log.info("LLM calls last minute: moderation={} ask={} commentary={} summary={} remaining={}",
                s.moderation(), s.ask(), s.commentary(), s.summary(), s.remaining());
    }

    public int totalPerMinute() {
        return totalPerMinute;
    }

    public int reservedForPriority() {
        return reservedForPriority;
    }

    public int commentaryMaxPerMinute() {
        return commentaryMaxPerMinute;
    }

    private void prune(long now) {
        long cutoff = now - WINDOW_MS;
        while (!window.isEmpty() && window.peekFirst().timestampMs() <= cutoff) {
            window.removeFirst();
        }
    }
}
