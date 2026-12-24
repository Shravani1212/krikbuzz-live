package com.krikbuzz.live.ai.quota;

import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * Shared rolling-60s and daily LLM call budget across all AI features.
 * Defaults:
 * - 9 calls/min total (moderation + Ask reserved >= 5/min, commentary <= 4/min).
 * - Commentary daily max: 25 (app.llm.commentary-daily-max).
 * - Summary daily max: 6 (app.llm.summary-daily-max).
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

    public record DailyCounts(int moderation, int ask, int commentary, int summary) {}

    private record Entry(long timestampMs, Category category) {}

    static final long WINDOW_MS = 60_000L;
    static final int DEFAULT_TOTAL_PER_MINUTE = 9;
    static final int DEFAULT_RESERVED_FOR_PRIORITY = 5;
    static final int DEFAULT_COMMENTARY_MAX_PER_MINUTE = 4;
    static final int DEFAULT_COMMENTARY_DAILY_MAX = 25;
    static final int DEFAULT_SUMMARY_DAILY_MAX = 6;

    private static final Logger log = LoggerFactory.getLogger(LlmBudget.class);

    private final int totalPerMinute;
    private final int reservedForPriority;
    private final int commentaryMaxPerMinute;
    private final int commentaryDailyMax;
    private final int summaryDailyMax;
    private final ModelQuotaRegistry quotaRegistry;
    private final LongSupplier clockMs;
    private final Deque<Entry> window = new ArrayDeque<>();

    private LocalDate currentDayUtc;
    private int moderationToday;
    private int askToday;
    private int commentaryToday;
    private int summaryToday;

    @Autowired
    public LlmBudget(AppProperties props, ModelQuotaRegistry quotaRegistry) {
        this(
                props.llm() != null && props.llm().budget() != null
                        ? props.llm().budget().totalPerMinute() : DEFAULT_TOTAL_PER_MINUTE,
                props.llm() != null && props.llm().budget() != null
                        ? props.llm().budget().reservedForPriority() : DEFAULT_RESERVED_FOR_PRIORITY,
                props.llm() != null && props.llm().budget() != null
                        ? props.llm().budget().commentaryMaxPerMinute() : DEFAULT_COMMENTARY_MAX_PER_MINUTE,
                props.llm() != null ? props.llm().commentaryDailyMax() : DEFAULT_COMMENTARY_DAILY_MAX,
                props.llm() != null ? props.llm().summaryDailyMax() : DEFAULT_SUMMARY_DAILY_MAX,
                quotaRegistry,
                System::currentTimeMillis
        );
    }

    public LlmBudget(int totalPerMinute,
                     int reservedForPriority,
                     int commentaryMaxPerMinute,
                     LongSupplier clockMs) {
        this(totalPerMinute, reservedForPriority, commentaryMaxPerMinute,
                DEFAULT_COMMENTARY_DAILY_MAX, DEFAULT_SUMMARY_DAILY_MAX, null, clockMs);
    }

    public LlmBudget(int totalPerMinute,
                     int reservedForPriority,
                     int commentaryMaxPerMinute,
                     int commentaryDailyMax,
                     int summaryDailyMax,
                     ModelQuotaRegistry quotaRegistry,
                     LongSupplier clockMs) {
        this.totalPerMinute = Math.max(1, totalPerMinute);
        this.reservedForPriority = Math.max(0, Math.min(reservedForPriority, this.totalPerMinute));
        this.commentaryMaxPerMinute = Math.max(0, Math.min(commentaryMaxPerMinute, this.totalPerMinute));
        this.commentaryDailyMax = Math.max(0, commentaryDailyMax);
        this.summaryDailyMax = Math.max(0, summaryDailyMax);
        this.quotaRegistry = quotaRegistry;
        this.clockMs = clockMs;
        this.currentDayUtc = utcDate(clockMs.getAsLong());
    }

    public synchronized boolean tryAcquire(Category category) {
        long now = clockMs.getAsLong();
        prune(now);
        rollDayIfNeeded(now);

        if (category == Category.COMMENTARY && commentaryToday >= commentaryDailyMax) {
            return false;
        }
        if (category == Category.SUMMARY && summaryToday >= summaryDailyMax) {
            return false;
        }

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
        switch (category) {
            case MODERATION -> moderationToday++;
            case ASK -> askToday++;
            case COMMENTARY -> commentaryToday++;
            case SUMMARY -> summaryToday++;
        }
        return true;
    }

    public synchronized Snapshot snapshot() {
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
        int remaining = Math.max(0, totalPerMinute - totalUsed);
        return new Snapshot(moderation, ask, commentary, summary, remaining);
    }

    public synchronized DailyCounts dailyCounts() {
        rollDayIfNeeded(clockMs.getAsLong());
        return new DailyCounts(moderationToday, askToday, commentaryToday, summaryToday);
    }

    @Scheduled(fixedRate = 60_000L, initialDelay = 60_000L)
    public void logLastMinuteUsage() {
        Snapshot s = snapshot();
        log.info("LLM calls last minute: moderation={} ask={} commentary={} summary={} remaining={}",
                s.moderation(), s.ask(), s.commentary(), s.summary(), s.remaining());
        if (quotaRegistry != null) {
            for (ModelQuotaRegistry.ModelStatus status : quotaRegistry.snapshot(clockMs.getAsLong())) {
                log.info("LLM daily remaining {}/{}={}",
                        status.provider(), status.model(), status.dailyRemaining());
            }
        }
    }

    public int totalPerMinute() { return totalPerMinute; }
    public int reservedForPriority() { return reservedForPriority; }
    public int commentaryMaxPerMinute() { return commentaryMaxPerMinute; }
    public int commentaryDailyMax() { return commentaryDailyMax; }
    public int summaryDailyMax() { return summaryDailyMax; }

    private void prune(long now) {
        long cutoff = now - WINDOW_MS;
        while (!window.isEmpty() && window.peekFirst().timestampMs() <= cutoff) {
            window.removeFirst();
        }
    }

    private void rollDayIfNeeded(long now) {
        LocalDate today = utcDate(now);
        if (!today.equals(currentDayUtc)) {
            currentDayUtc = today;
            moderationToday = 0;
            askToday = 0;
            commentaryToday = 0;
            summaryToday = 0;
        }
    }

    private static LocalDate utcDate(long epochMs) {
        return Instant.ofEpochMilli(epochMs).atZone(ZoneOffset.UTC).toLocalDate();
    }
}
