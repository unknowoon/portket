package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Goal 단위 리밸런싱 분석 결과 — 이중 밴드 임계값(Dual-Band Threshold) 적용.
 *
 * <p>{@code overallAction} 이 HOLD 이면 자산군 항목 action 도 모두 HOLD 로 고정된다.
 * REBALANCE 일 때만 자산군별 INCREASE/DECREASE 권고가 산출된다.</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoalRebalancingOutput {

    private BigDecimal totalValue;
    private int horizonMonths;

    /** 트리거 결과 — HOLD | REBALANCE | DATA_UNAVAILABLE. */
    private String overallAction;

    @Builder.Default
    private boolean valuationComplete = true;
    @Builder.Default
    private List<ValuationIssue> missingData = List.of();

    /** 이탈(breach) 된 자산군 이름 목록. overallAction=HOLD 면 빈 리스트. */
    private List<String> breaches;

    /** 적용된 절대 편차 밴드 τ_abs, 단위 %p. */
    private BigDecimal appliedTauAbs;

    /** 적용된 상대 편차 밴드 τ_rel, 단위 %. */
    private BigDecimal appliedTauRel;

    /** 분석 시각(UTC). 가격의 기준 시각을 뜻하지 않는다. */
    private Instant asOf;

    private List<Item> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private AssetClass assetClass;
        // percent 단위 (예: 60.00 = 60%)
        private BigDecimal targetWeight;
        private BigDecimal currentWeight;
        /** 절대 드리프트 d_abs = w_cur − w_tgt, 단위 %p. {@code deltaWeight} 와 동일 값(별칭). */
        private BigDecimal deltaWeight;
        /** 상대 드리프트 d_rel = (w_cur − w_tgt) / w_tgt, 단위 %. 목표 0% 이면 null. */
        private BigDecimal deltaRelWeight;
        private BigDecimal targetValue;
        private BigDecimal currentValue;
        private BigDecimal deltaValue;
        private Action action;
        /** 두 밴드 중 어느 하나라도 초과한 경우 true. */
        private boolean breached;
    }

    public enum Action {
        INCREASE, DECREASE, HOLD
    }
}
