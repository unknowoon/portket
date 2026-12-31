package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PortfolioSummaryOutput {

    private int portfolioCount;
    private int instrumentCount;
    private BigDecimal totalValue;            // 현재 평가액
    private BigDecimal totalCost;             // 총 투자원가
    private BigDecimal totalGain;             // 평가액 - 원가
    private BigDecimal totalGainPct;          // (평가액 - 원가) / 원가 * 100 (원가 0 이면 null)
    private List<HoldingAllocationOutput.AllocationItem> assetClassAllocation;
    private GoalSummary goal;                 // Goal 미설정이면 null
    @Builder.Default
    private boolean valuationComplete = true;
    @Builder.Default
    private List<ValuationIssue> missingData = List.of();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GoalSummary {
        private Map<AssetClass, BigDecimal> targetAllocation; // 비율 (0~1)
        private int horizonMonths;
    }
}
