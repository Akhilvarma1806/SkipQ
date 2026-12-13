package com.akhil.skipq.dto;

import com.akhil.skipq.entity.Token;
import com.akhil.skipq.entity.TokenStatus;

import java.time.Instant;

public record TokenResponse(
        Long id,
        Long serviceId,
        String serviceName,
        Integer tokenNumber,
        TokenStatus status,
        long peopleAhead,
        long estimatedWaitMinutes,
        Instant createdAt,
        Instant calledAt,
        Instant completedAt
) {
    public static TokenResponse from(Token token, long peopleAhead, long estimatedWaitMinutes) {
        return new TokenResponse(
                token.getId(),
                token.getServiceCounter().getId(),
                token.getServiceCounter().getName(),
                token.getTokenNumber(),
                token.getStatus(),
                peopleAhead,
                estimatedWaitMinutes,
                token.getCreatedAt(),
                token.getCalledAt(),
                token.getCompletedAt()
        );
    }
}
