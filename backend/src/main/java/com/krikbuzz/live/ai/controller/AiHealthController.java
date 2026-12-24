package com.krikbuzz.live.ai.controller;

import com.krikbuzz.live.ai.quota.LlmBudget;
import com.krikbuzz.live.ai.quota.ModelQuotaRegistry;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Public operational health endpoint for AI quotas, cooldowns, and usage counters.
 * Contains NO API keys or secrets.
 */
@RestController
public class AiHealthController {

    private final ModelQuotaRegistry quotaRegistry;
    private final LlmBudget llmBudget;

    public AiHealthController(ModelQuotaRegistry quotaRegistry, LlmBudget llmBudget) {
        this.quotaRegistry = quotaRegistry;
        this.llmBudget = llmBudget;
    }

    @GetMapping("/api/health/ai")
    public AiHealthResponse aiHealth() {
        return new AiHealthResponse(
                quotaRegistry.snapshot(),
                llmBudget.snapshot(),
                llmBudget.dailyCounts(),
                llmBudget.commentaryDailyMax(),
                llmBudget.summaryDailyMax()
        );
    }

    public record AiHealthResponse(
            List<ModelQuotaRegistry.ModelStatus> models,
            LlmBudget.Snapshot countsLastMinute,
            LlmBudget.DailyCounts countsToday,
            int commentaryDailyMax,
            int summaryDailyMax
    ) {}
}
