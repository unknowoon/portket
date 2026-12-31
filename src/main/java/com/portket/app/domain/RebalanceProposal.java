package com.portket.app.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(name = "rebalance_proposals")
public class RebalanceProposal extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "portfolio_id", nullable = false)
    private Portfolio portfolio;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "total_investment_amount", precision = 18, scale = 2, nullable = false)
    private BigDecimal totalInvestmentAmount;

    @Column(name = "total_cost", precision = 18, scale = 2, nullable = false)
    private BigDecimal totalCost;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false)
    private String items;

    // τ_abs — 추천 시점에 적용된 절대 편차 밴드 (%p)
    @Column(name = "applied_tau_abs", precision = 5, scale = 2)
    private BigDecimal appliedTauAbs;

    // τ_rel — 추천 시점에 적용된 상대 편차 밴드 (%)
    @Column(name = "applied_tau_rel", precision = 5, scale = 2)
    private BigDecimal appliedTauRel;

    // HOLD | REBALANCE | DATA_UNAVAILABLE
    @Column(name = "overall_action", length = 16)
    private String overallAction;

    // 이탈 자산군 이름 목록 — List<String> 의 JSON
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "breaches", columnDefinition = "jsonb")
    private String breaches;

    // 자산군 단위 결과 — RebalancingOutput.AssetClassItem 리스트의 JSON
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "asset_class_items", columnDefinition = "jsonb")
    private String assetClassItems;

    // 권고 생성 시각 (UTC)
    @Column(name = "as_of")
    private Instant asOf;

    // 금액 필드 통화 — 신규 행 'KRW', 과거 행 NULL=native 불명
    @Column(name = "amount_currency", length = 3)
    private String amountCurrency;

    // 결측 종목 제외로 목표 비중이 재정규화되었는지
    @Column(name = "targets_renormalized")
    private Boolean targetsRenormalized;

    // 평가 불가 종목 목록 — RebalancingOutput.UnpricedInstrument 리스트의 JSON
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unpriced_instruments", columnDefinition = "jsonb")
    private String unpricedInstruments;

    /** 저장 당시 종목·태그 목표별 진단. 과거 제안은 null이며 현재 목표로 재계산하지 않는다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "component_items", columnDefinition = "jsonb")
    private String componentItems;

    @Column(name = "trade_plan_available")
    private Boolean tradePlanAvailable;

    @Column(name = "trade_plan_unavailable_reason", length = 500)
    private String tradePlanUnavailableReason;
}
