package com.portket.app.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HoldingAllocationOutput {

    private AllocationAxis axis;
    private BigDecimal totalValue;
    private List<AllocationItem> items;
    @Builder.Default
    private boolean valuationComplete = true;
    @Builder.Default
    private List<ValuationIssue> missingData = List.of();

    @Getter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class AllocationItem {
        // 축의 각 bucket 명 (enum 이름 또는 "UNCLASSIFIED")
        private String bucket;
        private BigDecimal value;
        private BigDecimal weight; // percent, scale 2 (예: 45.30)
    }
}
