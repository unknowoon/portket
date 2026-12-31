package com.portket.app.service.support;

import java.math.BigDecimal;

/**
 * 이중 밴드 임계값(Dual-Band Threshold)의 단일 출처.
 *
 * <p>주의: {@code rebalance_policies} 테이블 컬럼 DEFAULT는
 * Java 상수를 참조할 수 없어 여기에 편입되지 않는다. 기본값을 바꿀 때는 두 곳을 함께 고칠 것.</p>
 */
public final class RebalanceBands {

    /** τ_abs 기본값 — 절대 편차 허용 밴드, 단위 %p. */
    public static final BigDecimal DEFAULT_TAU_ABS = new BigDecimal("5.00");

    /** τ_rel 기본값 — 상대 편차 허용 밴드, 단위 %. */
    public static final BigDecimal DEFAULT_TAU_REL = new BigDecimal("25.00");

    private RebalanceBands() {
    }

    /**
     * 이중 밴드 OR 판정.
     *
     * @param dAbs         절대 드리프트 d_abs = w_cur − w_tgt (%p)
     * @param dRel         상대 드리프트 d_rel (%). 목표 비중 0% 이면 null(정의 불가)
     * @param currentValue 현재 평가액 — 목표 0% 인데 보유분이 남아 있으면 무한 이탈로 breach
     * @param tauAbs       적용 τ_abs (%p)
     * @param tauRel       적용 τ_rel (%)
     */
    public static boolean breached(BigDecimal dAbs, BigDecimal dRel, BigDecimal currentValue,
                                   BigDecimal tauAbs, BigDecimal tauRel) {
        return dAbs.abs().compareTo(tauAbs) > 0
                || (dRel != null && dRel.abs().compareTo(tauRel) > 0)
                // 목표 0%인데 보유분이 남아 있으면 d_rel 정의 불가 → 무한 이탈 처리.
                || (dRel == null && currentValue.signum() > 0);
    }
}
