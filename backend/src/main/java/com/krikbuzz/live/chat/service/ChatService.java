package com.krikbuzz.live.chat.service;

import com.krikbuzz.live.chat.entity.ChatMessage;
import com.krikbuzz.live.chat.repository.ChatMessageRepository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.ai.service.ModerationService;
import com.krikbuzz.live.auth.service.JwtService;
import com.krikbuzz.live.common.exception.ApiException;
import com.krikbuzz.live.match.repository.MatchRepository;
import com.krikbuzz.live.ws.MatchHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int MIN_LEN = 1;
    private static final int MAX_LEN = 300;
    private static final int MAX_LIMIT = 200;

    private final ChatMessageRepository chatMessageRepository;
    private final MatchRepository matchRepository;
    private final ChatRateLimiter rateLimiter;
    private final ModerationService moderationService;
    private final MatchHub matchHub;
    private final ObjectMapper objectMapper;

    public ChatService(ChatMessageRepository chatMessageRepository,
                       MatchRepository matchRepository,
                       ChatRateLimiter rateLimiter,
                       ModerationService moderationService,
                       MatchHub matchHub,
                       ObjectMapper objectMapper) {
        this.chatMessageRepository = chatMessageRepository;
        this.matchRepository = matchRepository;
        this.rateLimiter = rateLimiter;
        this.moderationService = moderationService;
        this.matchHub = matchHub;
        this.objectMapper = objectMapper;
    }

    public ChatMessageDto postMessage(String matchId, JwtService.AuthenticatedUser user, String rawText) {
        if (!matchRepository.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND", "Match not found: " + matchId);
        }

        String text = rawText == null ? "" : rawText.trim();
        if (text.length() < MIN_LEN || text.length() > MAX_LEN) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Message text must be 1-300 characters");
        }

        // Rate limit BEFORE moderation so spam cannot burn Gemini quota.
        ChatRateLimiter.RateLimitResult limit = rateLimiter.tryAcquire(user.id());
        if (!limit.allowed()) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED",
                    "Too many messages. Please wait before sending again.",
                    limit.retryAfterSeconds());
        }

        ModerationService.ModerationResult mod = moderationService.moderate(text);
        if (!mod.allowed()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MODERATION_BLOCKED",
                    mod.reason());
        }

        Instant now = Instant.now();
        ChatMessage saved = chatMessageRepository.save(new ChatMessage(matchId, user.id(), text, now));
        ChatMessageDto dto = new ChatMessageDto(
                saved.getId(),
                saved.getUserId(),
                user.name(),
                saved.getText(),
                saved.getCreatedAt().toEpochMilli()
        );

        broadcastQuietly(matchId, new ChatBroadcastMessage(
                "chat",
                dto.id(),
                dto.userId(),
                dto.userName(),
                dto.text(),
                dto.ts()
        ));
        return dto;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageDto> getRecentMessages(String matchId, int requestedLimit) {
        if (!matchRepository.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MATCH_NOT_FOUND", "Match not found: " + matchId);
        }
        int limit = Math.max(1, Math.min(requestedLimit, MAX_LIMIT));
        List<ChatMessageRepository.ChatMessageView> latestDesc =
                chatMessageRepository.findLatestByMatchId(matchId, PageRequest.of(0, limit));
        List<ChatMessageDto> ordered = new ArrayList<>(latestDesc.size());
        for (ChatMessageRepository.ChatMessageView view : latestDesc) {
            ordered.add(new ChatMessageDto(
                    view.getId(),
                    view.getUserId(),
                    view.getUserName(),
                    view.getText(),
                    view.getCreatedAt().toEpochMilli()
            ));
        }
        Collections.reverse(ordered);
        return ordered;
    }

    private void broadcastQuietly(String matchId, ChatBroadcastMessage payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            matchHub.broadcast(matchId, json);
        } catch (Exception ex) {
            log.error("Failed to broadcast chat message for match {}: {}", matchId, ex.getMessage());
        }
    }

    public record ChatMessageDto(Long id, java.util.UUID userId, String userName, String text, long ts) {}

    public record ChatBroadcastMessage(
            String type,
            Long id,
            java.util.UUID userId,
            String userName,
            String text,
            long ts
    ) {}
}
