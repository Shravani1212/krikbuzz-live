package com.krikbuzz.live.ai;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FallbackLlmClientTest {

    @Test
    void failsOverFromGroqToGeminiOn429AndRespectsCooldown() throws Exception {
        LlmClient groq = mock(LlmClient.class);
        LlmClient gemini = mock(LlmClient.class);
        when(groq.isConfigured()).thenReturn(true);
        when(gemini.isConfigured()).thenReturn(true);
        when(groq.generateJson(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("Groq HTTP 429 (rate_limit_exceeded): quota exhausted"));
        when(gemini.generateJson(anyString(), anyString(), any()))
                .thenReturn("{\"tool\":\"current_score\",\"args\":{}}");

        AtomicLong clock = new AtomicLong(10_000L);
        FallbackLlmClient chain = new FallbackLlmClient(
                List.of(
                        new FallbackLlmClient.NamedProvider("groq", groq),
                        new FallbackLlmClient.NamedProvider("gemini", gemini)
                ),
                60_000L,
                clock::get
        );

        // First call: tries Groq -> 429 -> puts Groq in 60s cooldown -> succeeds on Gemini
        String r1 = chain.generateJson("sys", "score?", Duration.ofSeconds(3));
        assertEquals("{\"tool\":\"current_score\",\"args\":{}}", r1);
        verify(groq, times(1)).generateJson(anyString(), anyString(), any());
        verify(gemini, times(1)).generateJson(anyString(), anyString(), any());

        // 10s later: Groq is still cooling down -> goes straight to Gemini
        clock.addAndGet(10_000L);
        String r2 = chain.generateJson("sys", "score again?", Duration.ofSeconds(3));
        assertEquals("{\"tool\":\"current_score\",\"args\":{}}", r2);
        verify(groq, times(1)).generateJson(anyString(), anyString(), any());
        verify(gemini, times(2)).generateJson(anyString(), anyString(), any());

        // After cooldown expires: tries Groq again and uses it once recovered
        clock.addAndGet(55_000L);
        doReturn("{\"tool\":\"top_scorer\",\"args\":{}}").when(groq).generateJson(anyString(), anyString(), any());
        String r3 = chain.generateJson("sys", "top scorer?", Duration.ofSeconds(3));
        assertEquals("{\"tool\":\"top_scorer\",\"args\":{}}", r3);
        verify(groq, times(2)).generateJson(anyString(), anyString(), any());
        verify(gemini, times(2)).generateJson(anyString(), anyString(), any());
    }

    @Test
    void skipsUnconfiguredPrimaryAndUsesFallback() throws Exception {
        LlmClient groq = mock(LlmClient.class);
        LlmClient gemini = mock(LlmClient.class);
        when(groq.isConfigured()).thenReturn(false);
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateText(anyString(), anyString(), any())).thenReturn("Crisp commentary line.");

        FallbackLlmClient chain = new FallbackLlmClient(List.of(
                new FallbackLlmClient.NamedProvider("groq", groq),
                new FallbackLlmClient.NamedProvider("gemini", gemini)
        ));

        assertTrue(chain.isConfigured());
        assertEquals("Crisp commentary line.", chain.generateText("sys", "ball", Duration.ofSeconds(3)));
        verify(groq, never()).generateText(anyString(), anyString(), any());
        verify(gemini, times(1)).generateText(anyString(), anyString(), any());
    }

    @Test
    void throwsLastErrorWhenAllProvidersFailSoCallersUseLocalTemplates() throws Exception {
        LlmClient groq = mock(LlmClient.class);
        LlmClient gemini = mock(LlmClient.class);
        when(groq.isConfigured()).thenReturn(true);
        when(gemini.isConfigured()).thenReturn(true);
        when(groq.generateText(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("Groq HTTP 429: limit"));
        when(gemini.generateText(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("Gemini HTTP 429: quota"));

        FallbackLlmClient chain = new FallbackLlmClient(
                List.of(
                        new FallbackLlmClient.NamedProvider("groq", groq),
                        new FallbackLlmClient.NamedProvider("gemini", gemini)
                ),
                60_000L,
                () -> 1_000L
        );

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> chain.generateText("sys", "ball", Duration.ofSeconds(3)));
        assertTrue(ex.getMessage().contains("Gemini HTTP 429"));
    }
}
