package com.krikbuzz.live.ai.client;

import com.krikbuzz.live.ai.service.LlmStartupCheck;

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

    @Test
    void hardErrors401And403And404UseTenMinuteCooldownWhileTimeoutUsesSixtySeconds() throws Exception {
        for (String errMsg : List.of("Groq HTTP 401 (invalid_api_key)", "Groq HTTP 403 (forbidden)", "Groq HTTP 404 (not_found)")) {
            LlmClient groq = mock(LlmClient.class);
            LlmClient gemini = mock(LlmClient.class);
            when(groq.isConfigured()).thenReturn(true);
            when(groq.model()).thenReturn("openai/gpt-oss-20b");
            when(gemini.isConfigured()).thenReturn(true);
            when(gemini.model()).thenReturn("gemini-3.5-flash-lite");
            when(groq.generateText(anyString(), anyString(), any())).thenThrow(new RuntimeException(errMsg));
            when(gemini.generateText(anyString(), anyString(), any())).thenReturn("ok-from-gemini");

            AtomicLong clock = new AtomicLong(0L);
            FallbackLlmClient chain = new FallbackLlmClient(
                    List.of(
                            new FallbackLlmClient.NamedProvider("groq", groq),
                            new FallbackLlmClient.NamedProvider("gemini", gemini)
                    ),
                    60_000L,
                    10 * 60_000L,
                    clock::get
            );

            assertEquals("ok-from-gemini", chain.generateText("sys", "hi", Duration.ofSeconds(3)));
            clock.addAndGet(9 * 60_000L); // still within 10m
            assertEquals("ok-from-gemini", chain.generateText("sys", "hi", Duration.ofSeconds(3)));
            verify(groq, times(1)).generateText(anyString(), anyString(), any());

            clock.addAndGet(2 * 60_000L); // past 10m -> retries groq
            assertEquals("ok-from-gemini", chain.generateText("sys", "hi", Duration.ofSeconds(3)));
            verify(groq, times(2)).generateText(anyString(), anyString(), any());
        }

        // Timeout uses 60s cooldown
        LlmClient groqTimeout = mock(LlmClient.class);
        LlmClient geminiBackup = mock(LlmClient.class);
        when(groqTimeout.isConfigured()).thenReturn(true);
        when(groqTimeout.model()).thenReturn("openai/gpt-oss-20b");
        when(geminiBackup.isConfigured()).thenReturn(true);
        when(geminiBackup.model()).thenReturn("gemini-3.5-flash-lite");
        when(groqTimeout.generateText(anyString(), anyString(), any()))
                .thenThrow(new java.net.http.HttpTimeoutException("request timed out"));
        when(geminiBackup.generateText(anyString(), anyString(), any())).thenReturn("backup");

        AtomicLong clock = new AtomicLong(0L);
        FallbackLlmClient timeoutChain = new FallbackLlmClient(
                List.of(
                        new FallbackLlmClient.NamedProvider("groq", groqTimeout),
                        new FallbackLlmClient.NamedProvider("gemini", geminiBackup)
                ),
                60_000L,
                10 * 60_000L,
                clock::get
        );
        timeoutChain.generateText("sys", "hi", Duration.ofSeconds(3));
        clock.addAndGet(30_000L); // still inside 60s
        timeoutChain.generateText("sys", "hi", Duration.ofSeconds(3));
        verify(groqTimeout, times(1)).generateText(anyString(), anyString(), any());

        clock.addAndGet(35_000L); // past 60s -> retries
        timeoutChain.generateText("sys", "hi", Duration.ofSeconds(3));
        verify(groqTimeout, times(2)).generateText(anyString(), anyString(), any());
    }

    @Test
    void startupSelfCheckLogsOkAndFailureWithProviderAndModel() throws Exception {
        LlmClient groq = mock(LlmClient.class);
        when(groq.isConfigured()).thenReturn(true);
        when(groq.model()).thenReturn("openai/gpt-oss-20b");
        when(groq.generateText(anyString(), anyString(), any())).thenReturn("OK");

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(LlmStartupCheck.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            LlmStartupCheck check = new LlmStartupCheck(new FallbackLlmClient(
                    List.of(new FallbackLlmClient.NamedProvider("groq", groq))));
            assertEquals(45, check.delaySeconds());
            assertEquals(Duration.ofSeconds(10), check.timeout());
            check.runSelfCheck();
            assertTrue(appender.list.stream()
                    .anyMatch(e -> e.getFormattedMessage().contains("LLM groq/openai/gpt-oss-20b OK")));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void startupSelfCheckIsInformationalOnlyAndNeverTriggersCooldown() throws Exception {
        LlmClient groq = mock(LlmClient.class);
        when(groq.isConfigured()).thenReturn(true);
        when(groq.model()).thenReturn("openai/gpt-oss-20b");
        when(groq.generateText(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("Groq HTTP 404 (not_found): model missing"))
                .thenReturn("recovered");

        FallbackLlmClient chain = new FallbackLlmClient(
                List.of(new FallbackLlmClient.NamedProvider("groq", groq)),
                60_000L,
                10 * 60_000L,
                () -> 1_000L
        );

        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(LlmStartupCheck.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            new LlmStartupCheck(chain).runSelfCheck();
            assertTrue(appender.list.stream()
                    .anyMatch(e -> e.getFormattedMessage().contains("LLM groq/openai/gpt-oss-20b FAILED: Groq HTTP 404")));
        } finally {
            logger.detachAppender(appender);
        }

        // Because the self-check is informational only, groq is NOT in cooldown and is called directly next.
        assertEquals("recovered", chain.generateText("sys", "hi", Duration.ofSeconds(3)));
        verify(groq, times(2)).generateText(anyString(), anyString(), any());
    }
}
