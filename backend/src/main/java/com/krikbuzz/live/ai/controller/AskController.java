package com.krikbuzz.live.ai.controller;

import com.krikbuzz.live.ai.dto.AskRequest;
import com.krikbuzz.live.ai.service.AskService;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/matches/{id}/ask")
public class AskController {

    private final AskService askService;

    public AskController(AskService askService) {
        this.askService = askService;
    }

    /**
     * Public endpoint (no auth required) so fans can query live match stats immediately.
     */
    @PostMapping
    public Map<String, String> ask(
            @PathVariable String id,
            @Valid @RequestBody AskRequest request) {
        return Map.of("answer", askService.ask(id, request.question()));
    }
}
