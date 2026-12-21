package com.krikbuzz.live.match;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final MatchService matchService;

    public MatchController(MatchService matchService) {
        this.matchService = matchService;
    }

    @GetMapping
    public Map<String, Object> listMatches() {
        return Map.of("matches", matchService.listMatches());
    }

    @GetMapping("/{id}/balls")
    public Map<String, List<BallDto>> getBalls(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") int since) {
        return Map.of("balls", matchService.getBallsSince(id, Math.max(since, 0)));
    }
}
