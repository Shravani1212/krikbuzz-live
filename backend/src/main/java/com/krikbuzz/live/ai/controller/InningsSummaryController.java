package com.krikbuzz.live.ai.controller;

import com.krikbuzz.live.ai.service.InningsSummaryService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/matches/{id}/summaries")
public class InningsSummaryController {

    private final InningsSummaryService summaryService;

    public InningsSummaryController(InningsSummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @GetMapping
    public Map<String, List<InningsSummaryService.InningsSummaryDto>> getSummaries(@PathVariable String id) {
        return Map.of("summaries", summaryService.getSummaries(id));
    }
}
