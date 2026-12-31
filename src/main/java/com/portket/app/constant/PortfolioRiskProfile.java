package com.portket.app.constant;

/**
 * 포트폴리오 자체의 위험 성향 분류.
 *
 * <p>{@link RiskLevel} 은 투자자 본인의 risk tolerance(InvestorProfile.riskLevel) 를 표현하며
 * 3단계인 반면, 본 enum 은 포트폴리오 카드/스위처 UI 에서 사용하는 4단계 분류다.
 * 두 도메인은 의미가 다르므로 별도 enum 으로 유지한다.</p>
 *
 * <p>DB 무결성: portfolios.risk_profile 컬럼에 동일한 4개 값으로 CHECK 제약을 두고 있다.</p>
 */
public enum PortfolioRiskProfile {
    CONSERVATIVE,
    MODERATELY_CONSERVATIVE,
    GROWTH,
    AGGRESSIVE
}
