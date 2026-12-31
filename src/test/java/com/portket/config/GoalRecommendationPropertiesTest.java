package com.portket.config;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.RiskLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 추천 배분표 바인딩 회귀 잠금.
 *
 * <p>yml 의 정수 키(1~5)가 {@code Map<Integer, ...>} 로 바인딩되지 않으면 추천이
 * 조용히 500 으로 떨어진다. 온보딩 첫 화면이 막히는 경로라 잠가 둔다.
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("추천 자산 배분 설정 바인딩")
class GoalRecommendationPropertiesTest {

    private static final BigDecimal TOLERANCE = new BigDecimal("0.0001");

    @Autowired
    private GoalRecommendationProperties properties;

    @Test
    @DisplayName("riskScore 1~5 가 모두 바인딩된다")
    void bindsEveryRiskScore() {
        for (int score = RiskLevel.MIN_RISK_SCORE; score <= RiskLevel.MAX_RISK_SCORE; score++) {
            assertThat(properties.allocation())
                    .as("riskScore %d 배분", score)
                    .containsKey(score);
        }
    }

    @Test
    @DisplayName("각 단계의 비중 합계가 1.00 이다")
    void allocationSumsToOne() {
        properties.allocation().forEach((score, allocation) -> {
            BigDecimal sum = allocation.values().stream()
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(sum.subtract(BigDecimal.ONE).abs())
                    .as("riskScore %d 합계는 1.00 이어야 한다 (실제 %s)", score, sum)
                    .isLessThanOrEqualTo(TOLERANCE);
        });
    }

    @Test
    @DisplayName("진단 결과(RiskLevel)가 가리키는 단계가 모두 배분표에 있다")
    void everyRiskLevelResolvesToAllocation() {
        for (RiskLevel level : RiskLevel.values()) {
            Map<AssetClass, BigDecimal> allocation =
                    properties.allocation().get(level.toRiskScore());
            assertThat(allocation)
                    .as("%s → riskScore %d", level, level.toRiskScore())
                    .isNotNull()
                    .isNotEmpty();
        }
    }

    @Test
    @DisplayName("기본 투자 기간이 설정되어 있다")
    void hasDefaultHorizon() {
        assertThat(properties.defaultHorizonMonths()).isPositive();
    }
}
