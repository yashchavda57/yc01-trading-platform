package com.chavd.yc01.riskservice.dto;

import lombok.Builder;

@Builder
public record RiskCheckResponse(boolean approved, String reason) {

    public static RiskCheckResponse approve() {
        return RiskCheckResponse.builder().approved(true).build();
    }

    public static RiskCheckResponse reject(String reason) {
        return RiskCheckResponse.builder().approved(false).reason(reason).build();
    }
}
