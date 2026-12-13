package com.akhil.skipq.dto;

import jakarta.validation.constraints.NotNull;

public record CreateTokenRequest(
        @NotNull(message = "serviceId is required")
        Long serviceId
) {
}
