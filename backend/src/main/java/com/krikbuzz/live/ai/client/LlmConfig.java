package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.quota.LlmBudget;
import com.krikbuzz.live.ai.quota.ModelQuotaRegistry;

import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.*;

/**
 * Selects the active LLM provider chain with per-task Groq model routing.
 * Default: Groq task model -> other distinct Groq models -> Gemini (when fallback enabled).
 * Set LLM_PROVIDER=gemini to put Gemini first.
 */
@Configuration
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    @Primary
    public LlmClient llmClient(AppProperties props,
                               GroqClient baseGroqClient,
                               GeminiClient geminiClient,
                               ModelQuotaRegistry quotaRegistry) {
        String provider = props.llm() != null && props.llm().provider() != null
                ? props.llm().provider().trim().toLowerCase()
                : "groq";
        boolean fallbackEnabled = props.llm() == null || props.llm().fallbackEnabled();

        AppProperties.Groq groqProps = props.groq();
        String defaultModel = baseGroqClient.model();
        String mCommentary = groqProps != null ? groqProps.modelCommentary() : defaultModel;
        String mModeration = groqProps != null ? groqProps.modelModeration() : defaultModel;
        String mAsk = groqProps != null ? groqProps.modelAsk() : defaultModel;
        String mSummary = groqProps != null ? groqProps.modelSummary() : defaultModel;

        Map<String, GroqClient> groqPool = new LinkedHashMap<>();
        for (String m : List.of(mCommentary, mModeration, mAsk, mSummary, defaultModel)) {
            if (m != null && !m.isBlank()) {
                groqPool.computeIfAbsent(m.trim(), baseGroqClient::withModel);
            }
        }

        Map<LlmBudget.Category, List<TaskRoutingLlmClient.NamedProvider>> chains = new EnumMap<>(LlmBudget.Category.class);
        chains.put(LlmBudget.Category.COMMENTARY, buildChain(provider, fallbackEnabled, mCommentary, groqPool, geminiClient));
        chains.put(LlmBudget.Category.MODERATION, buildChain(provider, fallbackEnabled, mModeration, groqPool, geminiClient));
        chains.put(LlmBudget.Category.ASK, buildChain(provider, fallbackEnabled, mAsk, groqPool, geminiClient));
        chains.put(LlmBudget.Category.SUMMARY, buildChain(provider, fallbackEnabled, mSummary, groqPool, geminiClient));

        log.info("Active LLM routing provider={} fallbackEnabled={} groqModels(commentary={}, moderation={}, ask={}, summary={}) groqConfigured={} geminiConfigured={} geminiModel={}",
                provider, fallbackEnabled, mCommentary, mModeration, mAsk, mSummary,
                baseGroqClient.isConfigured(), geminiClient.isConfigured(), geminiClient.model());

        return new TaskRoutingLlmClient(chains, quotaRegistry);
    }

    private List<TaskRoutingLlmClient.NamedProvider> buildChain(String primaryProvider,
                                                                boolean fallbackEnabled,
                                                                String preferredGroqModel,
                                                                Map<String, GroqClient> groqPool,
                                                                GeminiClient geminiClient) {
        List<TaskRoutingLlmClient.NamedProvider> out = new ArrayList<>();
        TaskRoutingLlmClient.NamedProvider gemini = new TaskRoutingLlmClient.NamedProvider("gemini", geminiClient);

        if ("gemini".equals(primaryProvider)) {
            out.add(gemini);
            if (fallbackEnabled) {
                addGroqModels(out, preferredGroqModel, groqPool);
            }
            return out;
        }

        // Groq primary: preferred task model first, then other distinct Groq models, then Gemini.
        if (fallbackEnabled) {
            addGroqModels(out, preferredGroqModel, groqPool);
            out.add(gemini);
        } else {
            GroqClient primary = groqPool.get(preferredGroqModel);
            if (primary != null) {
                out.add(new TaskRoutingLlmClient.NamedProvider("groq", primary));
            }
        }
        return out;
    }

    private void addGroqModels(List<TaskRoutingLlmClient.NamedProvider> out,
                               String preferredGroqModel,
                               Map<String, GroqClient> groqPool) {
        GroqClient preferred = groqPool.get(preferredGroqModel);
        if (preferred != null) {
            out.add(new TaskRoutingLlmClient.NamedProvider("groq", preferred));
        }
        for (Map.Entry<String, GroqClient> entry : groqPool.entrySet()) {
            if (!entry.getKey().equals(preferredGroqModel)) {
                out.add(new TaskRoutingLlmClient.NamedProvider("groq", entry.getValue()));
            }
        }
    }
}
