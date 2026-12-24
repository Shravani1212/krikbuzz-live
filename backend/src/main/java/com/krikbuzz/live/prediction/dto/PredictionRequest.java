package com.krikbuzz.live.prediction.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record PredictionRequest(
        @NotNull(message = "innings is required")
        Integer innings,

        @NotNull(message = "over is required")
        Integer over,

        @NotBlank(message = "bucket is required")
        String bucket
) {}
