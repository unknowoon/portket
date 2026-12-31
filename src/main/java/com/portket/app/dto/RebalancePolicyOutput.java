package com.portket.app.dto;

import com.portket.app.domain.RebalancePolicy;
import com.portket.app.service.support.RebalanceBands;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RebalancePolicyOutput {

    private Long portfolioId;
    private BigDecimal targetBand;
    private BigDecimal driftThreshold;
    // 정책 행이 없어 기본값으로 응답된 경우 true. 프론트가 "아직 미설정" 표시 가능.
    private boolean isDefault;

    public static RebalancePolicyOutput from(RebalancePolicy p) {
        return RebalancePolicyOutput.builder()
                .portfolioId(p.getPortfolioId())
                .targetBand(p.getTargetBand())
                .driftThreshold(p.getDriftThreshold())
                .isDefault(false)
                .build();
    }

    public static RebalancePolicyOutput defaults(Long portfolioId) {
        return RebalancePolicyOutput.builder()
                .portfolioId(portfolioId)
                .targetBand(RebalanceBands.DEFAULT_TAU_ABS)      // τ_abs, %p
                .driftThreshold(RebalanceBands.DEFAULT_TAU_REL)  // τ_rel, %
                .isDefault(true)
                .build();
    }
}
