package com.krikbuzz.live.chat.service;

import com.krikbuzz.live.chat.entity.ChatMessage;
import com.krikbuzz.live.chat.repository.ChatMessageRepository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.ai.service.ModerationService;
import com.krikbuzz.live.auth.service.JwtService;
import com.krikbuzz.live.auth.entity.Role;
import com.krikbuzz.live.common.exception.ApiException;
import com.krikbuzz.live.match.repository.MatchRepository;
import com.krikbuzz.live.ws.MatchHub;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ChatServiceTest {

    private ChatMessageRepository chatRepo;
    private MatchRepository matchRepo;
    private ChatRateLimiter rateLimiter;
    private ModerationService moderation;
    private MatchHub matchHub;
    private ObjectMapper objectMapper;
    private ChatService service;

    @BeforeEach
    void setUp() {
        chatRepo = mock(ChatMessageRepository.class);
        matchRepo = mock(MatchRepository.class);
        rateLimiter = mock(ChatRateLimiter.class);
        moderation = mock(ModerationService.class);
        matchHub = mock(MatchHub.class);
        objectMapper = new ObjectMapper().findAndRegisterModules();
        service = new ChatService(chatRepo, matchRepo, rateLimiter, moderation, matchHub, objectMapper);
        when(matchRepo.existsById("demo")).thenReturn(true);
    }

    private JwtService.AuthenticatedUser fan() {
        return new JwtService.AuthenticatedUser(UUID.randomUUID(), "fan@test.com", "Ravi", Role.FAN);
    }

    @Test
    void checksRateLimitBeforeModeration() {
        JwtService.AuthenticatedUser user = fan();
        when(rateLimiter.tryAcquire(user.id())).thenReturn(new ChatRateLimiter.RateLimitResult(false, 7));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.postMessage("demo", user, "hello"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, ex.getStatus());
        assertEquals("RATE_LIMITED", ex.getCode());
        assertEquals(7, ex.getRetryAfterSeconds());
        verifyNoInteractions(moderation, chatRepo, matchHub);
    }

    @Test
    void moderationBlockedMessageIsNotStoredOrBroadcast() {
        JwtService.AuthenticatedUser user = fan();
        when(rateLimiter.tryAcquire(user.id())).thenReturn(new ChatRateLimiter.RateLimitResult(true, 0));
        when(moderation.moderate("bad text"))
                .thenReturn(new ModerationService.ModerationResult(false, "Harassment"));

        ApiException ex = assertThrows(ApiException.class,
                () -> service.postMessage("demo", user, "bad text"));
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, ex.getStatus());
        assertEquals("MODERATION_BLOCKED", ex.getCode());
        verifyNoInteractions(chatRepo, matchHub);
    }

    @Test
    void cleanMessageIsStoredAndBroadcastWithChatType() throws Exception {
        JwtService.AuthenticatedUser user = fan();
        when(rateLimiter.tryAcquire(user.id())).thenReturn(new ChatRateLimiter.RateLimitResult(true, 0));
        when(moderation.moderate("terrible bowling"))
                .thenReturn(ModerationService.ModerationResult.allow());
        when(chatRepo.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            var f = ChatMessage.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(m, 42L);
            return m;
        });

        ChatService.ChatMessageDto dto = service.postMessage("demo", user, "  terrible bowling  ");
        assertEquals(42L, dto.id());
        assertEquals(user.id(), dto.userId());
        assertEquals("Ravi", dto.userName());
        assertEquals("terrible bowling", dto.text());
        assertTrue(dto.ts() > 0);

        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(matchHub).broadcast(eq("demo"), jsonCaptor.capture());
        JsonNode node = objectMapper.readTree(jsonCaptor.getValue());
        assertEquals("chat", node.path("type").asText());
        assertEquals(42L, node.path("id").asLong());
        assertEquals(user.id().toString(), node.path("userId").asText());
        assertEquals("Ravi", node.path("userName").asText());
        assertEquals("terrible bowling", node.path("text").asText());
        assertTrue(node.path("ts").asLong() > 0);
    }

    @Test
    void returnsLatestMessagesOldestFirst() {
        ChatMessageRepository.ChatMessageView newest = mock(ChatMessageRepository.ChatMessageView.class);
        when(newest.getId()).thenReturn(2L);
        when(newest.getUserId()).thenReturn(UUID.randomUUID());
        when(newest.getUserName()).thenReturn("Bob");
        when(newest.getText()).thenReturn("second");
        when(newest.getCreatedAt()).thenReturn(Instant.ofEpochMilli(2000));

        ChatMessageRepository.ChatMessageView older = mock(ChatMessageRepository.ChatMessageView.class);
        when(older.getId()).thenReturn(1L);
        when(older.getUserId()).thenReturn(UUID.randomUUID());
        when(older.getUserName()).thenReturn("Alice");
        when(older.getText()).thenReturn("first");
        when(older.getCreatedAt()).thenReturn(Instant.ofEpochMilli(1000));

        when(chatRepo.findLatestByMatchId("demo", PageRequest.of(0, 2)))
                .thenReturn(List.of(newest, older));

        List<ChatService.ChatMessageDto> result = service.getRecentMessages("demo", 2);
        assertEquals(2, result.size());
        assertEquals("first", result.get(0).text());
        assertEquals("second", result.get(1).text());
    }
}
