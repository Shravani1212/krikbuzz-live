package com.krikbuzz.live.ai;

import java.time.Duration;

/**
 * Provider-agnostic LLM client interface used by Ask, Commentary, Innings Summaries, and Moderation.
 * Backed by Groq by default (app.llm.provider=groq), with Gemini still selectable via app.llm.provider=gemini.
 */
public interface LlmClient {

    boolean isConfigured();

    String generateJson(String systemInstruction, String userPrompt, Duration timeout) throws Exception;

    String generateText(String systemInstruction, String userPrompt, Duration timeout) throws Exception;

    default String model() {
        return "unknown";
    }
}
