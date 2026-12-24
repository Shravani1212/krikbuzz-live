package com.krikbuzz.live.chat.controller;

import com.krikbuzz.live.chat.service.ChatService;

import com.krikbuzz.live.auth.service.JwtService;
import com.krikbuzz.live.auth.entity.Role;
import com.krikbuzz.live.common.exception.ApiException;
import com.krikbuzz.live.common.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ChatControllerContractTest {

    private ChatService chatService;
    private JwtService.AuthenticatedUser currentUser;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        chatService = mock(ChatService.class);
        currentUser = new JwtService.AuthenticatedUser(UUID.randomUUID(), "fan@test.com", "Ravi", Role.FAN);

        HandlerMethodArgumentResolver principalResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthenticationPrincipal.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return currentUser;
            }
        };

        mockMvc = MockMvcBuilders.standaloneSetup(new ChatController(chatService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(principalResolver)
                .build();
    }

    @Test
    void returns401WithoutAuthenticatedUser() throws Exception {
        currentUser = null;
        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"hello\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void returns400OnEmptyAndOverlongText() throws Exception {
        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        String over300 = "a".repeat(301);
        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"" + over300 + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void returns429WithRetryAfterHeader() throws Exception {
        when(chatService.postMessage(eq("demo"), any(), eq("spam")))
                .thenThrow(new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                        "Too many messages", 6));

        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"spam\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "6"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void returns422WhenModerationBlocks() throws Exception {
        when(chatService.postMessage(eq("demo"), any(), eq("abuse")))
                .thenThrow(new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MODERATION_BLOCKED",
                        "Abusive content"));

        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"abuse\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MODERATION_BLOCKED"));
    }

    @Test
    void returns201OnCleanPostAnd200OnGet() throws Exception {
        ChatService.ChatMessageDto dto = new ChatService.ChatMessageDto(
                10L, currentUser.id(), "Ravi", "What a six!", 1_700_000_000_000L);
        when(chatService.postMessage(eq("demo"), any(), eq("What a six!"))).thenReturn(dto);
        when(chatService.getRecentMessages("demo", 50)).thenReturn(List.of(dto));

        mockMvc.perform(post("/api/matches/demo/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"What a six!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.userName").value("Ravi"))
                .andExpect(jsonPath("$.text").value("What a six!"));

        mockMvc.perform(get("/api/matches/demo/chat"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].text").value("What a six!"));
    }
}
