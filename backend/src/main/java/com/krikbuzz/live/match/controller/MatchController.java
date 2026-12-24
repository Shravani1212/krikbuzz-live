package com.krikbuzz.live.match.controller;

import com.krikbuzz.live.match.service.MatchService;
import com.krikbuzz.live.match.service.MatchSnapshotStore;

import com.krikbuzz.live.config.AppProperties;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private static final CacheControl SHORT_CACHE = CacheControl.maxAge(1, TimeUnit.SECONDS).cachePublic();

    private final MatchService matchService;
    private final int replayPageSize;

    public MatchController(MatchService matchService, AppProperties props) {
        this.matchService = matchService;
        this.replayPageSize = props.websocket() != null ? props.websocket().replayPageSize() : 500;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> listMatches(
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        MatchSnapshotStore.CachedResponse cached = matchService.getListCachedResponse();
        return toCachedEntity(cached, ifNoneMatch);
    }

    @GetMapping(value = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> getMatch(
            @PathVariable String id,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        MatchSnapshotStore.CachedResponse cached = matchService.getMatchCachedResponse(id);
        return toCachedEntity(cached, ifNoneMatch);
    }

    @GetMapping(value = "/{id}/balls", produces = MediaType.APPLICATION_JSON_VALUE)
    public void getBalls(
            @PathVariable String id,
            @RequestParam(defaultValue = "0") int since,
            HttpServletResponse response) throws IOException {
        // Validate match existence (checks snapshot cache first) before committing a 200 streaming JSON response.
        matchService.matchExistsFast(id);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        matchService.streamBallsSince(id, Math.max(since, 0), replayPageSize, response.getOutputStream());
    }

    private ResponseEntity<byte[]> toCachedEntity(MatchSnapshotStore.CachedResponse cached, String ifNoneMatch) {
        if (ifNoneMatch != null && !ifNoneMatch.isBlank() && etagMatches(ifNoneMatch, cached.eTag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .cacheControl(SHORT_CACHE)
                    .eTag(cached.eTag())
                    .build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(SHORT_CACHE)
                .eTag(cached.eTag())
                .body(cached.jsonBytes());
    }

    private static boolean etagMatches(String header, String currentEtag) {
        for (String part : header.split(",")) {
            String candidate = part.trim();
            if ("*".equals(candidate) || currentEtag.equals(candidate)) {
                return true;
            }
        }
        return false;
    }
}
