package com.akhil.skipq.dto;

import com.akhil.skipq.entity.ServiceCounter;

public record ServiceResponse(
        Long id,
        String name,
        Integer avgMinutes
) {
    public static ServiceResponse from(ServiceCounter serviceCounter) {
        return new ServiceResponse(
                serviceCounter.getId(),
                serviceCounter.getName(),
                serviceCounter.getAvgMinutes()
        );
    }
}
