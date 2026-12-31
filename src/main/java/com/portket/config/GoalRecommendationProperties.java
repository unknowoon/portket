package com.portket.config;

import com.portket.app.constant.AssetClass;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

/**
 * 투자자 성향별 기본 추천 자산 배분.
 *
 * <p>키는 riskScore(1~5)다. 성향 진단을 마친 사용자는 {@code RiskLevel#toRiskScore()} 로
 * 이 표를 참조하고, 진단 전 사용자(가입 직후 온보딩)는 고른 riskScore 로 직접 참조한다.
 * 표를 하나만 두는 이유는 두 경로가 서로 다른 배분을 추천하지 않게 하기 위해서다.
 */
@ConfigurationProperties(prefix = "goal.recommendation")
public record GoalRecommendationProperties(
        int defaultHorizonMonths,
        Map<Integer, Map<AssetClass, BigDecimal>> allocation
) {
}
