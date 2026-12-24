package com.krikbuzz.live.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChatRequest(
        @NotBlank(message = "Message text must not be blank")
        @Size(min = 1, max = 300, message = "Message text must be 1-300 characters")
        String text
) {}
