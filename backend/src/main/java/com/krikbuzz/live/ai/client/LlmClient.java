package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.quota.LlmBudget;

import java.time.Duration;

/**
 * Common abstraction for LLM providers (Groq, Gemini, fallback/task-routing chains).
 */
public interface LlmClient {
    boolean isConfigured();

    default String model() {
        return "unknown";
    }

    String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception;

    String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception;

    default String generateJsonForTask(LlmBudget.Category task,
                                       String systemInstruction,
                                       String userPrompt,
                                       Duration timeout) throws Exception {
        return generateJson(systemInstruction, userPrompt, timeout);
    }

    default String generateTextForTask(LlmBudget.Category task,
                                       String systemInstruction,
                                       String userPrompt,
                                       Duration timeout) throws Exception {
        return generateText(systemInstruction, userPrompt, timeout);
    }

    default boolean hasAvailableCandidate(LlmBudget.Category task,
                                          boolean isFour,
                                          int commentaryDailyUsed,
                                          int commentaryDailyMax,
                                          int summaryDailyUsed,
                                          int summaryDailyMax) {
        return isConfigured();
    }
}
