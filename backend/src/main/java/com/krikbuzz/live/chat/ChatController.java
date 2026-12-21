package com.krikbuzz.live.chat;

import com.krikbuzz.live.auth.JwtService;
import com.krikbuzz.live.common.ApiException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/matches/{id}/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public ResponseEntity<ChatService.ChatMessageDto> postMessage(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthenticatedUser user,
            @Valid @RequestBody ChatRequest request) {
        if (user == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(chatService.postMessage(id, user, request.text()));
    }

    @GetMapping
    public Map<String, List<ChatService.ChatMessageDto>> getMessages(
            @PathVariable String id,
            @RequestParam(defaultValue = "50") int limit) {
        return Map.of("messages", chatService.getRecentMessages(id, limit));
    }
}
