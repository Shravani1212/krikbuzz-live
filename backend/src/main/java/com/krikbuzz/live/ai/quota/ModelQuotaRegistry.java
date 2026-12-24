package com.krikbuzz.live.ai.quota;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Tracks per-provider/model daily request quota (from response headers like
 * x-ratelimit-remaining-requests) and cooldown end times (RPD/RPM/404/timeout).
 * Contains no secrets and is safe to expose via GET /api/health/ai.
 */
@Component
public class ModelQuotaRegistry {

    public static final int DEFAULT_DAILY_LIMIT = 100;
    private static final Logger log = LoggerFactory.getLogger(ModelQuotaRegistry.class);

    public record ModelStatus(
            String provider,
            String model,
            int dailyRemaining,
            int dailyLimit,
            Instant dailyResetAt,
            Instant cooldownUntil,
            String cooldownLimitType
    ) {}

    private static final class ModelState {
        final String provider;
        final String model;
        Integer dailyRemaining;
        int dailyLimit = DEFAULT_DAILY_LIMIT;
        long dailyResetAtMs;
        long cooldownUntilMs;
        String cooldownLimitType;
        boolean headerSeen;

        ModelState(String provider, String model) {
            this.provider = provider;
            this.model = model;
        }

        void resetIfExpired(long nowMs) {
            if (dailyResetAtMs > 0 && nowMs >= dailyResetAtMs) {
                dailyRemaining = dailyLimit;
                dailyResetAtMs = 0L;
                headerSeen = false;
            }
        }

        int effectiveRemaining(long nowMs) {
            resetIfExpired(nowMs);
            return dailyRemaining != null ? Math.max(0, dailyRemaining) : dailyLimit;
        }
    }

    private final ConcurrentHashMap<String, ModelState> states = new ConcurrentHashMap<>();
    private final LongSupplier clockMs;

    @Autowired
    public ModelQuotaRegistry() {
        this(System::currentTimeMillis);
    }

    public ModelQuotaRegistry(LongSupplier clockMs) {
        this.clockMs = clockMs;
    }

    public void register(String provider, String model) {
        stateFor(provider, model);
    }

    public void updateFromHeaders(String provider,
                                  String model,
                                  Integer remainingRequests,
                                  Integer limitRequests,
                                  Long resetDelayMs,
                                  long nowMs) {
        ModelState state = stateFor(provider, model);
        synchronized (state) {
            if (limitRequests != null && limitRequests > 0) {
                state.dailyLimit = limitRequests;
            }
            if (remainingRequests != null && remainingRequests >= 0) {
                state.dailyRemaining = remainingRequests;
                state.headerSeen = true;
            }
            if (resetDelayMs != null && resetDelayMs > 0) {
                state.dailyResetAtMs = nowMs + resetDelayMs;
            }
        }
    }

    public void recordCooldown(String provider,
                               String model,
                               String limitType,
                               long cooldownMs,
                               long nowMs) {
        ModelState state = stateFor(provider, model);
        long until = nowMs + Math.max(1_000L, cooldownMs);
        synchronized (state) {
            if (until >= state.cooldownUntilMs) {
                state.cooldownUntilMs = until;
                state.cooldownLimitType = limitType;
            }
            if ("RPD".equals(limitType)) {
                state.dailyRemaining = 0;
                state.headerSeen = true;
                if (until > state.dailyResetAtMs) {
                    state.dailyResetAtMs = until;
                }
            }
        }
        log.warn("LLM cooldown set provider={} model={} limit={} durationMs={} clearsAt={}",
                provider, model, limitType, cooldownMs, Instant.ofEpochMilli(until));
    }

    public boolean isInCooldown(String provider, String model, long nowMs) {
        ModelState state = states.get(key(provider, model));
        if (state == null) {
            return false;
        }
        synchronized (state) {
            return nowMs < state.cooldownUntilMs;
        }
    }

    public int effectiveDailyRemaining(String provider, String model, long nowMs) {
        ModelState state = stateFor(provider, model);
        synchronized (state) {
            return state.effectiveRemaining(nowMs);
        }
    }

    public int effectiveDailyLimit(String provider, String model) {
        ModelState state = stateFor(provider, model);
        synchronized (state) {
            return state.dailyLimit;
        }
    }

    public boolean hasHeaderGauge(String provider, String model) {
        ModelState state = states.get(key(provider, model));
        if (state == null) {
            return false;
        }
        synchronized (state) {
            return state.headerSeen;
        }
    }

    /**
     * Checks daily reserve rules for a specific provider/model and task category:
     * - Moderation & Ask: allowed whenever remaining > 0 (they own the 60% daily reserve).
     * - Commentary: allowed only while remaining > 60% of daily limit, below commentaryDailyMax,
     *   and for fours only while remaining > 80% of daily limit.
     * - Summary: allowed only while remaining > 60% of daily limit and below summaryDailyMax.
     */
    public boolean canRunTask(String provider,
                              String model,
                              LlmBudget.Category category,
                              boolean isFour,
                              int commentaryDailyUsed,
                              int commentaryDailyMax,
                              int summaryDailyUsed,
                              int summaryDailyMax,
                              long nowMs) {
        if (isInCooldown(provider, model, nowMs)) {
            return false;
        }
        ModelState state = stateFor(provider, model);
        int limit;
        int remaining;
        synchronized (state) {
            remaining = state.effectiveRemaining(nowMs);
            limit = state.dailyLimit;
        }
        if (remaining <= 0) {
            return false;
        }
        if (category == LlmBudget.Category.MODERATION || category == LlmBudget.Category.ASK) {
            return true;
        }
        int reserve60 = (int) Math.ceil(limit * 0.60);
        if (remaining <= reserve60) {
            return false;
        }
        if (category == LlmBudget.Category.COMMENTARY) {
            if (commentaryDailyUsed >= commentaryDailyMax) {
                return false;
            }
            if (isFour) {
                int threshold80 = (int) Math.ceil(limit * 0.80);
                return remaining > threshold80;
            }
            return true;
        }
        if (category == LlmBudget.Category.SUMMARY) {
            return summaryDailyUsed < summaryDailyMax;
        }
        return true;
    }

    public List<ModelStatus> snapshot() {
        return snapshot(clockMs.getAsLong());
    }

    public List<ModelStatus> snapshot(long nowMs) {
        List<ModelStatus> out = new ArrayList<>(states.size());
        for (ModelState state : states.values()) {
            synchronized (state) {
                int rem = state.effectiveRemaining(nowMs);
                Instant resetAt = state.dailyResetAtMs > 0 ? Instant.ofEpochMilli(state.dailyResetAtMs) : null;
                Instant cooldownUntil = state.cooldownUntilMs > nowMs ? Instant.ofEpochMilli(state.cooldownUntilMs) : null;
                String cooldownType = cooldownUntil != null ? state.cooldownLimitType : null;
                out.add(new ModelStatus(state.provider, state.model, rem, state.dailyLimit, resetAt, cooldownUntil, cooldownType));
            }
        }
        out.sort(Comparator.comparing(ModelStatus::provider).thenComparing(ModelStatus::model));
        return out;
    }

    private ModelState stateFor(String provider, String model) {
        String p = provider == null || provider.isBlank() ? "unknown" : provider.trim();
        String m = model == null || model.isBlank() ? "unknown" : model.trim();
        return states.computeIfAbsent(key(p, m), k -> new ModelState(p, m));
    }

    private static String key(String provider, String model) {
        return provider + "/" + model;
    }
}
