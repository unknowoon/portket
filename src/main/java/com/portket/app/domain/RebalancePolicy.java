package com.portket.app.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

/**
 * 포트폴리오별 리밸런싱 정책 — 이중 밴드 임계값 (Dual-Band Threshold).
 *
 * <p>Portfolio 와 1:1. portfolio_id 가 PK 이자 FK ({@code @MapsId}).
 * 미설정 포트폴리오는 행이 없는 상태. Service 레이어에서 GET 시 정책 행이 없으면
 * 기본값 (targetBand=5.00 %p, driftThreshold=25.00 %) 으로 응답.</p>
 *
 * <p>목표 비중과 현재 비중의 차이를 두 방법으로 측정한다.
 * <ul>
 *   <li>{@code targetBand}     = τ_abs, 절대 편차 허용 밴드, 단위 <b>%p (percentage points)</b>.
 *       예: 5.00 → |w_cur − w_tgt| > 5%p 이면 트리거.</li>
 *   <li>{@code driftThreshold} = τ_rel, 상대 편차 허용 밴드, 단위 <b>% (percent of target)</b>.
 *       예: 25.00 → |(w_cur − w_tgt) / w_tgt| > 25% 이면 트리거.</li>
 * </ul>
 * 두 밴드는 OR 조건 — 어느 한쪽이라도 초과하면 해당 자산군/종목이 breach 로 분류된다.</p>
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(name = "rebalance_policies")
public class RebalancePolicy extends BaseEntity {

    @Id
    @Column(name = "portfolio_id")
    private Long portfolioId;

    @OneToOne(fetch = FetchType.LAZY)
    @MapsId
    @JoinColumn(name = "portfolio_id")
    private Portfolio portfolio;

    // τ_abs — 절대 편차 허용 밴드, 단위 %p (예: 5.00 = 5%p). CHECK 로 > 0 강제.
    @Column(name = "target_band", precision = 5, scale = 2, nullable = false)
    private BigDecimal targetBand;

    // τ_rel — 상대 편차 허용 밴드, 단위 % (예: 25.00 = 25%). CHECK 로 > 0 강제.
    @Column(name = "drift_threshold", precision = 5, scale = 2, nullable = false)
    private BigDecimal driftThreshold;

    /**
     * 임계 값 갱신. null 인자는 기존 값 보존 (PATCH semantic).
     */
    public void updateThresholds(BigDecimal targetBand, BigDecimal driftThreshold) {
        if (targetBand != null)     this.targetBand = targetBand;
        if (driftThreshold != null) this.driftThreshold = driftThreshold;
    }
}
