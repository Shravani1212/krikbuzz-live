package com.krikbuzz.live.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AskRequest(
        @NotBlank(message = "Question must not be blank")
        @Size(min = 1, max = 300, message = "Question must be 1-300 characters")
        String question
) {}
