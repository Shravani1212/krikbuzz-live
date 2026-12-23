package com.krikbuzz.live.ai;

import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Selects the active LLM provider (default: groq). Set LLM_PROVIDER=gemini to switch back to Gemini.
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
        if ("gemini".equals(provider)) {
            log.info("Active LLM provider: gemini (configured={})", geminiClient.isConfigured());
            return geminiClient;
        }
        log.info("Active LLM provider: groq model={} (configured={})", groqClient.model(), groqClient.isConfigured());
        return groqClient;
    }
}
