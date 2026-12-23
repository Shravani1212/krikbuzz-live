package com.krikbuzz.live.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Chains configured LLM providers (e.g. Groq -> Gemini).
 * On HTTP 429 / rate limit, places the failing provider on a temporary cooldown and transparently
 * tries the next configured provider so live AI features stay up when one quota runs out.
 */
public class FallbackLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(FallbackLlmClient.class);
    static final long DEFAULT_COOLDOWN_MS = 60_000L;

    private final List<ProviderSlot> providers;
    private final long cooldownMs;
    private final LongSupplier clockMs;

    public FallbackLlmClient(List<NamedProvider> providers) {
        this(providers, DEFAULT_COOLDOWN_MS, System::currentTimeMillis);
    }

    FallbackLlmClient(List<NamedProvider> providers, long cooldownMs, LongSupplier clockMs) {
        this.providers = new ArrayList<>(providers.size());
        for (NamedProvider p : providers) {
            this.providers.add(new ProviderSlot(p.name(), p.client()));
        }
        this.cooldownMs = Math.max(1_000L, cooldownMs);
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
    public String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return callWithFallback(client -> client.generateJson(systemInstruction, userPrompt, timeout));
    }

    @Override
    public String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception {
        return callWithFallback(client -> client.generateText(systemInstruction, userPrompt, timeout));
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
                String msg = ex.getMessage() == null ? "" : ex.getMessage();
                if (isRateLimited(msg)) {
                    slot.cooldownUntilMs.set(clockMs.getAsLong() + cooldownMs);
                    log.warn("LLM provider '{}' hit rate limit; cooling down for {}s and trying fallback ({})",
                            slot.name, cooldownMs / 1000L, msg);
                } else {
                    log.warn("LLM provider '{}' failed ({}); trying fallback", slot.name, msg);
                }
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

    private static boolean isRateLimited(String message) {
        String lower = message.toLowerCase();
        return lower.contains("http 429")
                || lower.contains("rate_limit")
                || lower.contains("resource_exhausted")
                || lower.contains("quota");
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
