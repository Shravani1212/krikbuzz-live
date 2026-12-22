package com.krikbuzz.live.match;

import com.krikbuzz.live.config.AppProperties;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final MatchService matchService;
    private final int replayPageSize;

    public MatchController(MatchService matchService, AppProperties props) {
        this.matchService = matchService;
        this.replayPageSize = props.websocket() != null ? props.websocket().replayPageSize() : 500;
    }

    @GetMapping
    public Map<String, Object> listMatches() {
        return Map.of("matches", matchService.listMatches());
    }

    @GetMapping(value = "/{id}/balls", produces = MediaType.APPLICATION_JSON_VALUE)
    public void getBalls(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") int since,
            HttpServletResponse response) throws IOException {
        // Validate match existence before committing a 200 streaming JSON response.
        matchService.findMatchOrThrow(id);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        matchService.streamBallsSince(id, Math.max(since, 0), replayPageSize, response.getOutputStream());
    }
}
