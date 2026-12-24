package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.quota.RateLimitParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Chains configured LLM providers (e.g. Groq -> Gemini).
 * - HTTP 401, 403, or 404: 10-minute cooldown, logs one WARN with model and reason.
 * - HTTP 429, rate limit, or timeout: 60-second cooldown, tries next provider.
 */
public class FallbackLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(FallbackLlmClient.class);
    static final long DEFAULT_RATE_LIMIT_COOLDOWN_MS = 60_000L;
    static final long DEFAULT_HARD_ERROR_COOLDOWN_MS = 10 * 60_000L;

    private final List<ProviderSlot> providers;
    private final long rateLimitCooldownMs;
    private final long hardErrorCooldownMs;
    private final LongSupplier clockMs;

    public FallbackLlmClient(List<NamedProvider> providers) {
        this(providers, DEFAULT_RATE_LIMIT_COOLDOWN_MS, DEFAULT_HARD_ERROR_COOLDOWN_MS, System::currentTimeMillis);
    }

    FallbackLlmClient(List<NamedProvider> providers, long rateLimitCooldownMs, LongSupplier clockMs) {
        this(providers, rateLimitCooldownMs, DEFAULT_HARD_ERROR_COOLDOWN_MS, clockMs);
    }

    FallbackLlmClient(List<NamedProvider> providers,
                      long rateLimitCooldownMs,
                      long hardErrorCooldownMs,
                      LongSupplier clockMs) {
        this.providers = new ArrayList<>(providers.size());
        for (NamedProvider p : providers) {
            this.providers.add(new ProviderSlot(p.name(), p.client()));
        }
        this.rateLimitCooldownMs = Math.max(1_000L, rateLimitCooldownMs);
        this.hardErrorCooldownMs = Math.max(1_000L, hardErrorCooldownMs);
        this.clockMs = clockMs;
    }

    @Override
    public boolean isConfigured() {
        for (ProviderSlot slot : providers) {
            if (slot.client.isConfigured()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String model() {
        for (ProviderSlot slot : providers) {
            if (slot.client.isConfigured()) {
                return slot.name + "/" + slot.client.model();
            }
        }
        return providers.isEmpty() ? "none" : providers.get(0).name + "/" + providers.get(0).client.model();
    }

    @Override
    public String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return callWithFallback(client -> client.generateJson(systemInstruction, userPrompt, timeout));
    }

    @Override
    public String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return callWithFallback(client -> client.generateText(systemInstruction, userPrompt, timeout));
    }

    public List<NamedProvider> providers() {
        List<NamedProvider> out = new ArrayList<>(providers.size());
        for (ProviderSlot slot : providers) {
            out.add(new NamedProvider(slot.name, slot.client));
        }
        return out;
    }

    void recordFailure(String providerName, Throwable ex) {
        for (ProviderSlot slot : providers) {
            if (slot.name.equals(providerName)) {
                applyCooldown(slot, ex);
                return;
            }
        }
    }

    private String callWithFallback(LlmCall call) throws Exception {
        long now = clockMs.getAsLong();
        Exception lastError = null;
        int attempted = 0;

        for (ProviderSlot slot : providers) {
            if (!slot.client.isConfigured()) {
                continue;
            }
            if (now < slot.cooldownUntilMs.get()) {
                continue;
            }
            attempted++;
            try {
                return call.invoke(slot.client);
            } catch (Exception ex) {
                lastError = ex;
                applyCooldown(slot, ex);
            }
        }

        if (lastError != null) {
            throw lastError;
        }
        if (attempted == 0) {
            throw new IllegalStateException("No LLM provider is currently available (all unconfigured or in cooldown)");
        }
        throw new IllegalStateException("All LLM providers failed");
    }

    private void applyCooldown(ProviderSlot slot, Throwable ex) {
        long now = clockMs.getAsLong();
        String model = slot.client.model();
        if (ex instanceof LlmRateLimitException rle) {
            slot.cooldownUntilMs.set(now + rle.cooldownMs());
            log.warn("LLM provider '{}' model={} hit {} limit; cooling down until {} ({})",
                    slot.name, model, rle.limitType(), java.time.Instant.ofEpochMilli(now + rle.cooldownMs()), rle.getMessage());
            return;
        }
        String msg = ex.getMessage() == null ? "" : ex.getMessage();
        if (isHardClientError(msg)) {
            slot.cooldownUntilMs.set(now + hardErrorCooldownMs);
            log.warn("LLM provider '{}' model={} hit auth/not-found error; skipping for {}m ({})",
                    slot.name, model, hardErrorCooldownMs / 60_000L, msg);
        } else if (isRateLimitedOrTimeout(ex, msg)) {
            String limitType = RateLimitParser.parseLimitType(msg);
            long cooldownMs = "RPD".equals(limitType) || msg.toLowerCase(Locale.ROOT).contains("try again in")
                    ? RateLimitParser.computeCooldownMs(msg, limitType, 0L)
                    : rateLimitCooldownMs;
            slot.cooldownUntilMs.set(now + cooldownMs);
            log.warn("LLM provider '{}' model={} hit {} limit/timeout; cooling down until {} ({})",
                    slot.name, model, limitType, java.time.Instant.ofEpochMilli(now + cooldownMs), msg);
        } else {
            log.warn("LLM provider '{}' model={} failed ({}); trying fallback", slot.name, model, msg);
        }
    }

    private static boolean isHardClientError(String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("http 404")
                || lower.contains("http 401")
                || lower.contains("http 403");
    }

    private static boolean isRateLimitedOrTimeout(Throwable ex, String message) {
        if (ex instanceof HttpTimeoutException) {
            return true;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("http 429")
                || lower.contains("rate_limit")
                || lower.contains("resource_exhausted")
                || lower.contains("quota")
                || lower.contains("timed out")
                || lower.contains("timeout");
    }

    @FunctionalInterface
    private interface LlmCall {
        String invoke(LlmClient client) throws Exception;
    }

    public record NamedProvider(String name, LlmClient client) {}

    private static final class ProviderSlot {
        final String name;
        final LlmClient client;
        final AtomicLong cooldownUntilMs = new AtomicLong();

        ProviderSlot(String name, LlmClient client) {
            this.name = name;
            this.client = client;
        }
    }
}
