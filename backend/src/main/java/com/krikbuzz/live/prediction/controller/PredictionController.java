package com.krikbuzz.live.prediction.controller;

import com.krikbuzz.live.prediction.dto.PredictionRequest;
import com.krikbuzz.live.prediction.service.PredictionService;

import com.krikbuzz.live.auth.service.JwtService;
import com.krikbuzz.live.common.exception.ApiException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/matches/{id}")
public class PredictionController {

    private final PredictionService predictionService;

    public PredictionController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @PostMapping("/predictions")
    public ResponseEntity<PredictionService.PredictionDto> createPrediction(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthenticatedUser user,
            @Valid @RequestBody PredictionRequest request) {
        if (user == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(predictionService.createPrediction(id, user.id(), request));
    }

    @GetMapping("/predictions/me")
    public Map<String, List<PredictionService.PredictionDto>> getMyPredictions(
            @PathVariable String id,
            @AuthenticationPrincipal JwtService.AuthenticatedUser user) {
        if (user == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required");
        }
        return Map.of("predictions", predictionService.getMyPredictions(id, user.id()));
    }

    @GetMapping("/leaderboard")
    public Map<String, List<PredictionService.LeaderboardEntry>> getLeaderboard(@PathVariable String id) {
        return Map.of("leaderboard", predictionService.getLeaderboard(id));
    }
}
