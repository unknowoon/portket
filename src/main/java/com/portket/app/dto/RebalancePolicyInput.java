package com.portket.app.dto;

import jakarta.validation.constraints.DecimalMin;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 리밸런싱 정책 PATCH 입력. null 인 필드는 기존 값 보존.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RebalancePolicyInput {

    @DecimalMin(value = "0.01", message = "targetBand 는 0보다 커야 합니다")
    private BigDecimal targetBand;

    @DecimalMin(value = "0.01", message = "driftThreshold 는 0보다 커야 합니다")
    private BigDecimal driftThreshold;
}
