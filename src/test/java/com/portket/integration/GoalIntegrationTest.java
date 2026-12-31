package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.RiskLevel;
import com.portket.app.domain.Goal;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.domain.User;
import com.portket.app.repository.GoalRepository;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.app.repository.UserRepository;
import com.portket.app.service.GoalService;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.TestDataBuilder;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("Goal 통합 테스트 (목표 설정)")
class GoalIntegrationTest {

    @Autowired private GoalService goalService;
    @Autowired private GoalRepository goalRepository;
    @Autowired private InvestorProfileRepository investorProfileRepository;
    @Autowired private UserRepository userRepository;

    private User testUser;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
    }

    @Test
    @DisplayName("최초 upsert - Goal 생성 및 JSONB 왕복")
    void upsertCreatesGoal() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            Goal saved = goalService.upsert(allocation("0.60", "0.35", "0.05"), 60);

            assertThat(saved.getId()).isNotNull();
            assertThat(saved.getHorizonMonths()).isEqualTo(60);

            Map<AssetClass, BigDecimal> parsed = goalService.parseAllocation(saved.getTargetAllocation());
            assertThat(parsed).containsKeys(AssetClass.STOCK, AssetClass.BOND, AssetClass.CASH);
            assertThat(parsed.get(AssetClass.STOCK)).isEqualByComparingTo("0.60");
        }
    }

    @Test
    @DisplayName("재설정 - 동일 user_id UPSERT (같은 row 유지)")
    void upsertUpdatesSameRow() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            Goal first = goalService.upsert(allocation("0.30", "0.60", "0.10"), 36);
            Long firstId = first.getId();

            Goal second = goalService.upsert(allocation("0.85", "0.10", "0.05"), 120);

            assertThat(second.getId()).isEqualTo(firstId);
            assertThat(second.getHorizonMonths()).isEqualTo(120);
            assertThat(goalRepository.count()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("getCurrentGoal - 설정 전이면 GOAL_NOT_FOUND")
    void getCurrentGoalNotFound() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            assertThatThrownBy(() -> goalService.getCurrentGoal())
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.GOAL_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("recommend - 성향 진단(MODERATE) 결과 기반 추천 반환")
    void recommendFromProfile() {
        investorProfileRepository.save(InvestorProfile.builder()
                .user(testUser)
                .totalScore(13)
                .riskLevel(RiskLevel.MODERATE)
                .answers("{\"AGE\":3}")
                .assessedAt(Instant.now())
                .build());

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            GoalService.Recommendation r = goalService.recommend();

            // 배분표 키는 riskScore(1~5)이고 MODERATE 는 3 을 가리킨다.
            assertThat(r.riskLevel()).isEqualTo(RiskLevel.MODERATE);
            assertThat(r.riskScore()).isEqualTo(3);
            assertThat(r.targetAllocation().get(AssetClass.STOCK)).isEqualByComparingTo("0.55");
            assertThat(r.horizonMonths()).isEqualTo(60);
        }
    }

    @Test
    @DisplayName("recommend(riskScore) - 성향 진단 전이라도 고른 톤으로 추천한다")
    void recommendByRiskScoreBeforeProfile() {
        // Arrange — InvestorProfile 을 저장하지 않는다(가입 직후 온보딩 상황).

        // Act
        GoalService.Recommendation r = goalService.recommend(1);

        // Assert
        assertThat(r.riskScore()).isEqualTo(1);
        assertThat(r.targetAllocation().get(AssetClass.STOCK)).isEqualByComparingTo("0.20");
        assertThat(r.targetAllocation().get(AssetClass.BOND)).isEqualByComparingTo("0.50");
    }

    private static Map<AssetClass, BigDecimal> allocation(String stock, String bond, String cash) {
        Map<AssetClass, BigDecimal> m = new EnumMap<>(AssetClass.class);
        m.put(AssetClass.STOCK, new BigDecimal(stock));
        m.put(AssetClass.BOND, new BigDecimal(bond));
        m.put(AssetClass.CASH, new BigDecimal(cash));
        return m;
    }
}
