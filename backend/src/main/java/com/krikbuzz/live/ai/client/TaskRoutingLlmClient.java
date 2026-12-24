package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.quota.LlmBudget;
import com.krikbuzz.live.ai.quota.ModelQuotaRegistry;
import com.krikbuzz.live.ai.quota.RateLimitParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * Per-task LLM router with independent per-model daily gauges and cooldowns.
 * Tries the task's primary model first, then falls back across other configured models
 * and providers before letting callers fall back to local templates.
 */
public class TaskRoutingLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(TaskRoutingLlmClient.class);
    static final long DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60_000L;
    static final long DEFAULT_HARD_ERROR_COOLDOWN_MS = 10 * 60_000L;

    public record NamedProvider(String name, LlmClient client) {}

    private final Map<LlmBudget.Category, List<NamedProvider>> taskChains;
    private final List<NamedProvider> allUniqueProviders;
    private final ModelQuotaRegistry quotaRegistry;
    private final long defaultRateLimitCooldownMs;
    private final long hardErrorCooldownMs;
    private final LongSupplier clockMs;

    public TaskRoutingLlmClient(Map<LlmBudget.Category, List<NamedProvider>> taskChains,
                                ModelQuotaRegistry quotaRegistry) {
        this(taskChains, quotaRegistry, DEFAULT_RATE_LIMIT_COOLDOWN_MS, DEFAULT_HARD_ERROR_COOLDOWN_MS,
                System::currentTimeMillis);
    }

    public TaskRoutingLlmClient(Map<LlmBudget.Category, List<NamedProvider>> taskChains,
                                ModelQuotaRegistry quotaRegistry,
                                long defaultRateLimitCooldownMs,
                                long hardErrorCooldownMs,
                                LongSupplier clockMs) {
        this.taskChains = new EnumMap<>(LlmBudget.Category.class);
        Map<String, NamedProvider> unique = new LinkedHashMap<>();
        for (Map.Entry<LlmBudget.Category, List<NamedProvider>> entry : taskChains.entrySet()) {
            List<NamedProvider> list = List.copyOf(entry.getValue());
            this.taskChains.put(entry.getKey(), list);
            for (NamedProvider p : list) {
                unique.putIfAbsent(p.name() + "/" + p.client().model(), p);
                if (quotaRegistry != null && p.client().isConfigured()) {
                    quotaRegistry.register(p.name(), p.client().model());
                }
            }
        }
        this.allUniqueProviders = List.copyOf(unique.values());
        this.quotaRegistry = quotaRegistry != null ? quotaRegistry : new ModelQuotaRegistry(clockMs);
        this.defaultRateLimitCooldownMs = Math.max(1_000L, defaultRateLimitCooldownMs);
        this.hardErrorCooldownMs = Math.max(1_000L, hardErrorCooldownMs);
        this.clockMs = clockMs;
    }

    public List<NamedProvider> uniqueProviders() {
        return allUniqueProviders;
    }

    List<NamedProvider> chainFor(LlmBudget.Category task) {
        List<NamedProvider> chain = taskChains.get(task);
        if (chain != null && !chain.isEmpty()) {
            return chain;
        }
        return allUniqueProviders;
    }

    @Override
    public boolean isConfigured() {
        for (NamedProvider p : allUniqueProviders) {
            if (p.client().isConfigured()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String model() {
        for (NamedProvider p : allUniqueProviders) {
            if (p.client().isConfigured()) {
                return p.name() + "/" + p.client().model();
            }
        }
        return allUniqueProviders.isEmpty() ? "none"
                : allUniqueProviders.get(0).name() + "/" + allUniqueProviders.get(0).client().model();
    }

    @Override
    public boolean hasAvailableCandidate(LlmBudget.Category task,
                                         boolean isFour,
                                         int commentaryDailyUsed,
                                         int commentaryDailyMax,
                                         int summaryDailyUsed,
                                         int summaryDailyMax) {
        long now = clockMs.getAsLong();
        for (NamedProvider p : chainFor(task)) {
            if (!p.client().isConfigured()) {
                continue;
            }
            if (quotaRegistry.canRunTask(p.name(), p.client().model(), task, isFour,
                    commentaryDailyUsed, commentaryDailyMax, summaryDailyUsed, summaryDailyMax, now)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return generateJsonForTask(LlmBudget.Category.ASK, systemInstruction, userPrompt, timeout);
    }

    @Override
    public String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return generateTextForTask(LlmBudget.Category.ASK, systemInstruction, userPrompt, timeout);
    }

    @Override
    public String generateJsonForTask(LlmBudget.Category task,
                                      String systemInstruction,
                                      String userPrompt,
                                      Duration timeout) throws Exception {
        return invokeChain(task, client -> client.generateJson(systemInstruction, userPrompt, timeout));
    }

    @Override
    public String generateTextForTask(LlmBudget.Category task,
                                      String systemInstruction,
                                      String userPrompt,
                                      Duration timeout) throws Exception {
        return invokeChain(task, client -> client.generateText(systemInstruction, userPrompt, timeout));
    }

    private String invokeChain(LlmBudget.Category task, LlmCall call) throws Exception {
        long now = clockMs.getAsLong();
        Exception lastError = null;
        int attempted = 0;

        for (NamedProvider slot : chainFor(task)) {
            String provider = slot.name();
            String model = slot.client().model();
            if (!slot.client().isConfigured()) {
                continue;
            }
            if (quotaRegistry.isInCooldown(provider, model, now)) {
                continue;
            }
            if (quotaRegistry.effectiveDailyRemaining(provider, model, now) <= 0) {
                continue;
            }
            attempted++;
            try {
                return call.invoke(slot.client());
            } catch (Exception ex) {
                lastError = ex;
                recordCooldown(provider, model, ex, now);
            }
        }

        if (lastError != null) {
            throw lastError;
        }
        if (attempted == 0) {
            throw new IllegalStateException("No LLM provider/model available for task=" + task
                    + " (all unconfigured, in cooldown, or daily quota exhausted)");
        }
        throw new IllegalStateException("All LLM providers failed for task=" + task);
    }

    private void recordCooldown(String provider, String model, Throwable ex, long nowMs) {
        if (ex instanceof LlmRateLimitException rle) {
            quotaRegistry.recordCooldown(provider, model, rle.limitType(), rle.cooldownMs(), nowMs);
            return;
        }
        String msg = ex.getMessage() == null ? "" : ex.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("http 404") || lower.contains("http 401") || lower.contains("http 403")) {
            quotaRegistry.recordCooldown(provider, model, "HTTP_AUTH_OR_NOT_FOUND", hardErrorCooldownMs, nowMs);
            log.warn("LLM provider='{}' model={} hit auth/not-found error; skipping until {} ({})",
                    provider, model, Instant.ofEpochMilli(nowMs + hardErrorCooldownMs), msg);
            return;
        }
        if (ex instanceof HttpTimeoutException || lower.contains("timed out") || lower.contains("timeout")) {
            quotaRegistry.recordCooldown(provider, model, "TIMEOUT", defaultRateLimitCooldownMs, nowMs);
            return;
        }
        if (lower.contains("http 429") || lower.contains("rate_limit")
                || lower.contains("resource_exhausted") || lower.contains("quota")) {
            String limitType = RateLimitParser.parseLimitType(msg);
            long cooldownMs = RateLimitParser.computeCooldownMs(msg, limitType, 0L);
            quotaRegistry.recordCooldown(provider, model, limitType, cooldownMs, nowMs);
            return;
        }
        log.warn("LLM provider='{}' model={} failed ({}); trying fallback", provider, model, msg);
    }

    @FunctionalInterface
    private interface LlmCall {
        String invoke(LlmClient client) throws Exception;
    }
}
