package com.krikbuzz.live.ai.service;

import com.krikbuzz.live.ai.client.FallbackLlmClient;
import com.krikbuzz.live.ai.client.GeminiClient;
import com.krikbuzz.live.ai.client.GroqClient;
import com.krikbuzz.live.ai.client.LlmClient;
import com.krikbuzz.live.ai.client.TaskRoutingLlmClient;

import com.krikbuzz.live.config.AppProperties;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Runs a delayed, informational-only startup self-check against configured LLM provider(s)
 * so Render/local logs show "LLM <provider>/<model> OK" or the exact failure.
 * Never puts any provider into cooldown.
 */
@Component
@Order(10)
@ConditionalOnProperty(name = "app.llm.startup-check-enabled", havingValue = "true", matchIfMissing = true)
public class LlmStartupCheck implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LlmStartupCheck.class);
    static final int DEFAULT_DELAY_SECONDS = 45;
    static final int DEFAULT_TIMEOUT_SECONDS = 10;

    private final LlmClient llmClient;
    private final int delaySeconds;
    private final Duration timeout;
    private final ScheduledExecutorService scheduler;

    @Autowired
    public LlmStartupCheck(LlmClient llmClient, AppProperties props) {
        this(
                llmClient,
                props.llm() != null ? props.llm().startupCheckDelaySeconds() : DEFAULT_DELAY_SECONDS,
                Duration.ofSeconds(props.llm() != null ? props.llm().startupCheckTimeoutSeconds() : DEFAULT_TIMEOUT_SECONDS)
        );
    }

    public LlmStartupCheck(LlmClient llmClient) {
        this(llmClient, DEFAULT_DELAY_SECONDS, Duration.ofSeconds(DEFAULT_TIMEOUT_SECONDS));
    }

    LlmStartupCheck(LlmClient llmClient, int delaySeconds, Duration timeout) {
        this.llmClient = llmClient;
        this.delaySeconds = Math.max(0, delaySeconds);
        this.timeout = timeout;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "llm-startup-check");
            t.setDaemon(true);
            return t;
        });
    }

    @Override
    public void run(ApplicationArguments args) {
        scheduler.schedule(this::runSelfCheck, delaySeconds, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }

    public int delaySeconds() {
        return delaySeconds;
    }

    public Duration timeout() {
        return timeout;
    }

    public void runSelfCheck() {
        if (llmClient instanceof TaskRoutingLlmClient routing) {
            for (TaskRoutingLlmClient.NamedProvider p : routing.uniqueProviders()) {
                checkOne(p.name(), p.client());
            }
        } else if (llmClient instanceof FallbackLlmClient fallback) {
            List<FallbackLlmClient.NamedProvider> chain = fallback.providers();
            for (FallbackLlmClient.NamedProvider p : chain) {
                checkOne(p.name(), p.client());
            }
        } else {
            checkOne(inferName(llmClient), llmClient);
        }
    }

    private void checkOne(String provider, LlmClient client) {
        String model = client.model();
        if (!client.isConfigured()) {
            log.info("LLM {}/{} SKIPPED (API key not configured)", provider, model);
            return;
        }
        try {
            String reply = client.generateText("Reply with the single word OK.", "Ping", timeout);
            log.info("LLM {}/{} OK (replyLen={})", provider, model, reply == null ? 0 : reply.length());
        } catch (Exception ex) {
            // Informational only: never put any provider into cooldown from the startup check.
            log.warn("LLM {}/{} FAILED: {}", provider, model, ex.getMessage());
        }
    }

    private static String inferName(LlmClient client) {
        if (client instanceof GroqClient) return "groq";
        if (client instanceof GeminiClient) return "gemini";
        return client.getClass().getSimpleName();
    }
}
