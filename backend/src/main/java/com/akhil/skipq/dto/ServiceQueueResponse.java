package com.akhil.skipq.dto;

import java.util.List;

public record ServiceQueueResponse(
        Long serviceId,
        String serviceName,
        List<TokenResponse> servingTokens,
        long waitingCount
) {
}
