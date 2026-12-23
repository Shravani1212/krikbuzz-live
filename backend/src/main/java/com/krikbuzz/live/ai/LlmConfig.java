package com.krikbuzz.live.ai;

import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.List;

/**
 * Selects the active LLM provider chain.
 * Default: Groq primary -> Gemini automatic fallback on quota/error.
 * Set LLM_PROVIDER=gemini to invert the order (Gemini -> Groq), or LLM_FALLBACK_ENABLED=false for single provider.
 */
@Configuration
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    @Primary
    public LlmClient llmClient(AppProperties props, GroqClient groqClient, GeminiClient geminiClient) {
        String provider = props.llm() != null && props.llm().provider() != null
                ? props.llm().provider().trim().toLowerCase()
                : "groq";
        boolean fallbackEnabled = props.llm() == null || props.llm().fallbackEnabled();

        if ("gemini".equals(provider)) {
            if (fallbackEnabled) {
                log.info("Active LLM chain: gemini (configured={}) -> groq (configured={}, model={})",
                        geminiClient.isConfigured(), groqClient.isConfigured(), groqClient.model());
                return new FallbackLlmClient(List.of(
                        new FallbackLlmClient.NamedProvider("gemini", geminiClient),
                        new FallbackLlmClient.NamedProvider("groq", groqClient)
                ));
            }
            log.info("Active LLM provider: gemini only (configured={})", geminiClient.isConfigured());
            return geminiClient;
        }

        if (fallbackEnabled) {
            log.info("Active LLM chain: groq (configured={}, model={}) -> gemini (configured={})",
                    groqClient.isConfigured(), groqClient.model(), geminiClient.isConfigured());
            return new FallbackLlmClient(List.of(
                    new FallbackLlmClient.NamedProvider("groq", groqClient),
                    new FallbackLlmClient.NamedProvider("gemini", geminiClient)
            ));
        }
        log.info("Active LLM provider: groq only model={} (configured={})", groqClient.model(), groqClient.isConfigured());
        return groqClient;
    }
}
