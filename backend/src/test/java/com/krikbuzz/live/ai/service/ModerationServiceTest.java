package com.krikbuzz.live.ai.service;

import com.krikbuzz.live.ai.client.GeminiClient;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ModerationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void localCheckBlocksSlursThreatsLeetspeakSpacingRepeatsAndDoxxing() {
        GeminiClient gemini = mock(GeminiClient.class);
        ModerationService service = new ModerationService(gemini, objectMapper);

        assertFalse(service.checkLocal("you are a f@gg0t").allowed());
        assertFalse(service.checkLocal("k i l l  y o u r s e l f").allowed());
        assertFalse(service.checkLocal("fuuuuck you bro").allowed());
        assertFalse(service.checkLocal("call him at 9876543210").allowed());
        assertFalse(service.checkLocal("n1gg3r").allowed());
    }

    @Test
    void localCheckAllowsCricketBanterAndCriticism() {
        GeminiClient gemini = mock(GeminiClient.class);
        ModerationService service = new ModerationService(gemini, objectMapper);

        assertTrue(service.checkLocal("terrible bowling").allowed());
        assertTrue(service.checkLocal("worst captain ever").allowed());
        assertTrue(service.checkLocal("what a trash shot, drop him!").allowed());
        assertTrue(service.checkLocal("Kohli is going to destroy this bowler tonight").allowed());
    }

    @Test
    void usesGeminiDecisionWhenConfiguredAndSkipsRemoteWhenLocalBlocks() throws Exception {
        GeminiClient gemini = mock(GeminiClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        ModerationService service = new ModerationService(gemini, objectMapper);

        // Local block must skip Gemini call
        ModerationService.ModerationResult localBlocked = service.moderate("f@gg0t");
        assertFalse(localBlocked.allowed());
        verifyNoInteractions(gemini);

        // Gemini block
        when(gemini.generateJson(anyString(), anyString(), eq(Duration.ofSeconds(3))))
                .thenReturn("{\"allowed\":false,\"reason\":\"Targeted harassment\"}");
        ModerationService.ModerationResult aiBlocked = service.moderate("subtle harassment phrase");
        assertFalse(aiBlocked.allowed());
        assertEquals("Targeted harassment", aiBlocked.reason());

        // Gemini allow
        when(gemini.generateJson(anyString(), anyString(), eq(Duration.ofSeconds(3))))
                .thenReturn("{\"allowed\":true,\"reason\":\"Normal cricket banter\"}");
        ModerationService.ModerationResult aiAllowed = service.moderate("terrible bowling");
        assertTrue(aiAllowed.allowed());
    }

    @Test
    void fallsBackToLocalCheckWhenGeminiTimesOutOrFailsOrReturnsInvalidJson() throws Exception {
        GeminiClient gemini = mock(GeminiClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        ModerationService service = new ModerationService(gemini, objectMapper);

        when(gemini.generateJson(anyString(), anyString(), any()))
                .thenThrow(new TimeoutException("timed out"));
        assertTrue(service.moderate("terrible bowling").allowed());

        doReturn("not json at all").when(gemini).generateJson(anyString(), anyString(), any());
        assertTrue(service.moderate("worst captain ever").allowed());

        // Unconfigured key skips remote call and allows clean message
        when(gemini.isConfigured()).thenReturn(false);
        clearInvocations(gemini);
        assertTrue(service.moderate("great six!").allowed());
        verify(gemini, never()).generateJson(anyString(), anyString(), any());
    }
}
