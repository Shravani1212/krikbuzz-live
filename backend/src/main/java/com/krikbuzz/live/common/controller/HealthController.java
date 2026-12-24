package com.krikbuzz.live.common.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    @GetMapping("/api/health")
    public Map<String, String> health() {
        return Map.of("status", "ok");
    }

    @GetMapping("/api/time")
    public Map<String, Long> time() {
        return Map.of("serverTs", System.currentTimeMillis());
    }
}
