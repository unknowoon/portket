package com.portket.app.constant;

public enum RiskLevel {

    CONSERVATIVE,
    MODERATE,
    AGGRESSIVE;

    /** 추천 배분표가 쓰는 성향 척도의 경계값. 온보딩 화면의 톤 선택과 같은 범위다. */
    public static final int MIN_RISK_SCORE = 1;
    public static final int MAX_RISK_SCORE = 5;

    public static RiskLevel fromScore(int totalScore) {
        if (totalScore < 5 || totalScore > 20) {
            throw new IllegalArgumentException("totalScore 는 5~20 범위여야 합니다: " + totalScore);
        }
        if (totalScore <= 10) return CONSERVATIVE;
        if (totalScore <= 15) return MODERATE;
        return AGGRESSIVE;
    }

    /**
     * 성향 3단계를 추천 배분표의 5단계 척도로 옮긴다.
     *
     * <p>배분표는 riskScore(1~5) 하나만 키로 쓴다. 진단을 마친 사용자는 이 매핑으로
     * 같은 표를 참조하고, 진단 전 사용자는 고른 riskScore 로 직접 참조한다 —
     * 두 경로가 서로 다른 배분을 추천하지 않게 하려는 것이다.
     */
    public int toRiskScore() {
        return switch (this) {
            case CONSERVATIVE -> 1;
            case MODERATE -> 3;
            case AGGRESSIVE -> 5;
        };
    }

    /** 5단계 척도를 성향 3단계로 되돌린다. 응답의 riskLevel 표기에 쓴다. */
    public static RiskLevel fromRiskScore(int riskScore) {
        validateRiskScore(riskScore);
        if (riskScore <= 2) return CONSERVATIVE;
        if (riskScore <= 3) return MODERATE;
        return AGGRESSIVE;
    }

    public static void validateRiskScore(int riskScore) {
        if (riskScore < MIN_RISK_SCORE || riskScore > MAX_RISK_SCORE) {
            throw new IllegalArgumentException(
                    "riskScore 는 " + MIN_RISK_SCORE + "~" + MAX_RISK_SCORE + " 범위여야 합니다: " + riskScore);
        }
    }
}
