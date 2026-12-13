package com.akhil.skipq.dto;

import com.akhil.skipq.entity.TokenStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateTokenStatusRequest(
        @NotNull(message = "status is required")
        TokenStatus status
) {
}
