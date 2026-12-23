package com.krikbuzz.live.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Runs a non-blocking startup self-check against configured LLM provider(s) so Render/local logs
 * immediately show "LLM <provider>/<model> OK" or the exact failure, and pre-applies cooldown
 * if a provider returns 401/403/404/429.
 */
@Component
@Order(10)
@ConditionalOnProperty(name = "app.llm.startup-check-enabled", havingValue = "true", matchIfMissing = true)
public class LlmStartupCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LlmStartupCheck.class);
    private static final Duration SELF_CHECK_TIMEOUT = Duration.ofSeconds(3);

    private final LlmClient llmClient;

    public LlmStartupCheck(LlmClient llmClient) {
        this.llmClient = llmClient;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread t = new Thread(this::runSelfCheck, "llm-startup-check");
        t.setDaemon(true);
        t.start();
    }

    void runSelfCheck() {
        if (llmClient instanceof FallbackLlmClient fallback) {
            List<FallbackLlmClient.NamedProvider> chain = fallback.providers();
            for (FallbackLlmClient.NamedProvider p : chain) {
                checkOne(p.name(), p.client(), fallback);
            }
        } else {
            checkOne(inferName(llmClient), llmClient, null);
        }
    }

    private void checkOne(String provider, LlmClient client, FallbackLlmClient fallback) {
        String model = client.model();
        if (!client.isConfigured()) {
            log.info("LLM {}/{} SKIPPED (API key not configured)", provider, model);
            return;
        }
        try {
            String reply = client.generateText("Reply with the single word OK.", "Ping", SELF_CHECK_TIMEOUT);
            log.info("LLM {}/{} OK (replyLen={})", provider, model, reply == null ? 0 : reply.length());
        } catch (Exception ex) {
            log.warn("LLM {}/{} FAILED: {}", provider, model, ex.getMessage());
            if (fallback != null) {
                fallback.recordFailure(provider, ex);
            }
        }
    }

    private static String inferName(LlmClient client) {
        if (client instanceof GroqClient) return "groq";
        if (client instanceof GeminiClient) return "gemini";
        return client.getClass().getSimpleName();
    }
}
