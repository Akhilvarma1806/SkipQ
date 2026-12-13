package com.akhil.skipq.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateServiceRequest(
        @NotBlank(message = "Service name is required")
        @Size(max = 255, message = "Service name must be at most 255 characters")
        String name,

        @NotNull(message = "Average minutes is required")
        @Min(value = 1, message = "Average minutes must be at least 1")
        @Max(value = 240, message = "Average minutes must be at most 240")
        Integer avgMinutes
) {
}
