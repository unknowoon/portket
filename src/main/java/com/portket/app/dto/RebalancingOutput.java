package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.ComponentType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 저장한 종목·태그 목표와 현재 보유를 비교한 결과. 모든 금액은 KRW 환산값이다.
 * 가격/환율이 부족하면 DATA_UNAVAILABLE 이며 거래를 생성하지 않는다.
 * 태그 내부 종목 배분은 추정하지 않고 componentItems 에 묶음별 진단만 제공한다.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RebalancingOutput {
    private Long portfolioId;
    private String portfolioName;

    /** 추천 기준 금액 = 현재 평가금액(KRW, priced 종목만) = Σ holding.quantity × KRW 환산 단가. */
    private BigDecimal totalInvestmentAmount;

    /** 진단 결과 — HOLD | REBALANCE | DATA_UNAVAILABLE. */
    private String action;

    /** 이탈 자산군 이름. 종목끼리의 편차만 있으면 REBALANCE 이어도 비어 있을 수 있다. */
    private List<String> breaches;

    /** 적용된 절대 편차 밴드 τ_abs, 단위 %p. */
    private BigDecimal appliedTauAbs;

    /** 적용된 상대 편차 밴드 τ_rel, 단위 %. */
    private BigDecimal appliedTauRel;

    private List<AssetClassItem> assetClassItems;

    /** 종목별 목표 평가액과 현재 평가액의 차이로 계산한 거래. 태그 목표가 있으면 비어 있다. */
    private List<RebalancingItem> items;

    /** 사용자가 설정한 종목·태그 목표별 진단. 동일 대상을 반복 지정한 비중은 합산한다. */
    private List<ComponentItem> componentItems;

    /** 가격/환율이 충분하고 종목별 목표가 있어 매매 수량을 계산할 수 있는지. */
    private boolean tradePlanAvailable;

    /** 매매 수량을 제공할 수 없는 사유. 거래 가능한 결과에서는 null. */
    private String tradePlanUnavailableReason;

    /** 신규 매수가 필요한 종목들의 매수 금액 합 (KRW). 거래 수수료·세금 미포함. HOLD 면 0. */
    private BigDecimal totalCost;

    /** 모든 금액 필드의 통화 — 항상 "KRW". */
    private String amountCurrency;

    /** 과거 응답 호환 필드. 신규 계산은 결측을 재정규화로 감추지 않으며 항상 false. */
    private boolean targetsRenormalized;

    /** 평가 불가(가격/환율 결측) 종목 목록. 하나라도 있으면 DATA_UNAVAILABLE. */
    private List<UnpricedInstrument> unpricedInstruments;

    /** 권고 생성 시각(UTC) — 실행 시점과의 괴리 추적용. */
    private Instant asOf;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ComponentItem {
        private ComponentType kind;
        /** 종목 ticker 또는 태그 이름. */
        private String name;
        private BigDecimal targetWeight;
        /** 전체 평가가 불완전하면 비중·편차·목표 금액은 null. */
        private BigDecimal currentWeight;
        private BigDecimal deltaAbsWeight;
        private BigDecimal deltaRelWeight;
        private BigDecimal targetValue;
        private BigDecimal currentValue;
        private BigDecimal deltaValue;
        private boolean breached;
        /** 다른 목표와 같은 종목을 포함하면 true. 현재 비중 합계는 100%를 넘을 수 있다. */
        private boolean overlapping;
        /** 이 목표에 속한 보유 자산을 모두 평가할 수 있는지. */
        private boolean priced;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AssetClassItem {
        private AssetClass assetClass;
        private BigDecimal targetWeight;       // 유효 목표 자산군 비중 (%, 재정규화 반영)
        private BigDecimal currentWeight;      // 현재 자산군 비중 (%)
        /** 절대 드리프트 d_abs = w_cur − w_tgt, 단위 %p. */
        private BigDecimal deltaAbsWeight;
        /** 상대 드리프트 d_rel = (w_cur − w_tgt) / w_tgt, 단위 %. 목표 0% 이면 null. */
        private BigDecimal deltaRelWeight;
        private BigDecimal targetValue;        // w_tgt × NAV (KRW)
        private BigDecimal currentValue;       // Σ q_s × p_s(KRW)  for s in k
        /** 자산군 ΔV_k = (w_tgt − w_cur) × NAV (KRW). 매수+/매도−. HOLD 면 0. */
        private BigDecimal deltaValue;
        private String action;                  // BUY | SELL | HOLD (자산군 전체 방향)
        /** 두 밴드 중 어느 하나라도 초과한 경우 true. */
        private boolean breached;
    }

    /**
     * 종목별 목표와 현재 상태. 필요 수량은 소수 4자리로 절사하고 매수액은 매도대금으로 제한한다.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RebalancingItem {
        private Long instrumentId;
        private String ticker;
        private String instrumentName;
        /** 종목이 속한 자산군. */
        private AssetClass assetClass;
        /** 자산군 내 종목 배분 비율 α_s — 유효 비중 / (자산군 유효 비중), 단위 % (자산군 내 합 = 100). 결측 종목이면 null. */
        private BigDecimal alpha;
        /** 포트폴리오 전체 대비 종목 목표 비중 (%, 사용자가 설정한 원본 값). */
        private BigDecimal targetWeight;
        /** 합계 허용오차를 보정한 목표 비중 (%). 전체 평가가 불완전하면 null. */
        private BigDecimal effectiveTargetWeight;
        /** 포트폴리오 전체 대비 종목 현재 비중 (%). 결측 종목이면 null. */
        private BigDecimal currentWeight;
        /** 종목 자체의 절대 드리프트 d_abs, 단위 %p. 전체 평가가 불완전하면 null. */
        private BigDecimal deltaAbsWeight;
        /** 종목 자체의 상대 드리프트 d_rel, 단위 %. 목표 0% 또는 전체 평가 불완전이면 null. */
        private BigDecimal deltaRelWeight;
        private BigDecimal targetValue;
        private BigDecimal currentValue;
        private BigDecimal currentQuantity;
        /** KRW 환산 단가. 결측 종목이면 null. */
        private BigDecimal currentPrice;
        /** 필요 수량 (절대값, 소수 4자리 — Holding.quantity 정합). 매도는 보유 수량으로 클램프. */
        private BigDecimal requiredQuantity;
        private BigDecimal requiredValue;
        private String action;                  // BUY | SELL | HOLD
        /** 종목 자체의 목표 편차가 두 밴드 중 어느 하나를 초과하면 true. */
        private boolean breached;
        /** 종목이 속한 자산군의 breach 여부(명시 이름). 과거 스냅샷에는 없을 수 있어 nullable. */
        private Boolean assetClassBreached;
        /** 평가 가능 여부 — 가격/환율 결측이면 false. 과거 스냅샷에는 없을 수 있어 nullable. */
        private Boolean priced;
    }

    /**
     * 평가 불가 종목 — 가격 결측(NO_PRICE) 또는 환율 결측(NO_FX)으로 계산에서 제외된 종목.
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UnpricedInstrument {
        private Long instrumentId;
        private String ticker;
        /** NO_PRICE | NO_FX. */
        private String reason;
    }
}
