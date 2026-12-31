package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.RiskLevel;
import com.portket.app.domain.Goal;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.domain.User;
import com.portket.app.repository.GoalRepository;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.config.GoalRecommendationProperties;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("GoalService 테스트 - 검증 및 추천 로직")
class GoalServiceTest {

    private GoalRepository goalRepository;
    private InvestorProfileRepository investorProfileRepository;
    private ObjectMapper objectMapper;
    private GoalRecommendationProperties recommendationProperties;
    private GoalService service;

    private User currentUser;

    @BeforeEach
    void setUp() {
        goalRepository = mock(GoalRepository.class);
        investorProfileRepository = mock(InvestorProfileRepository.class);
        objectMapper = new ObjectMapper();
        // 배분표 키는 riskScore(1~5). 진단 결과(RiskLevel)도 이 표를 참조한다.
        recommendationProperties = new GoalRecommendationProperties(60, Map.of(
                1, Map.of(AssetClass.STOCK, new BigDecimal("0.20"),
                        AssetClass.BOND, new BigDecimal("0.50"),
                        AssetClass.COMMODITY, new BigDecimal("0.10"),
                        AssetClass.CASH, new BigDecimal("0.20")),
                2, Map.of(AssetClass.STOCK, new BigDecimal("0.40"),
                        AssetClass.BOND, new BigDecimal("0.40"),
                        AssetClass.COMMODITY, new BigDecimal("0.10"),
                        AssetClass.CASH, new BigDecimal("0.10")),
                3, Map.of(AssetClass.STOCK, new BigDecimal("0.55"),
                        AssetClass.BOND, new BigDecimal("0.25"),
                        AssetClass.COMMODITY, new BigDecimal("0.12"),
                        AssetClass.CASH, new BigDecimal("0.08")),
                4, Map.of(AssetClass.STOCK, new BigDecimal("0.75"),
                        AssetClass.BOND, new BigDecimal("0.15"),
                        AssetClass.COMMODITY, new BigDecimal("0.05"),
                        AssetClass.CASH, new BigDecimal("0.05")),
                5, Map.of(AssetClass.STOCK, new BigDecimal("0.90"),
                        AssetClass.COMMODITY, new BigDecimal("0.05"),
                        AssetClass.CASH, new BigDecimal("0.05"))
        ));
        service = new GoalService(goalRepository, investorProfileRepository, objectMapper, recommendationProperties);
        currentUser = User.builder().id(1L).email("t@example.com").name("t").build();
    }

    @Test
    @DisplayName("upsert - 합계가 1.00 이 아니면 INVALID_GOAL")
    void rejectsAllocationSumMismatch() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);

            Map<AssetClass, BigDecimal> bad = new EnumMap<>(AssetClass.class);
            bad.put(AssetClass.STOCK, new BigDecimal("0.5"));
            bad.put(AssetClass.BOND, new BigDecimal("0.3"));

            assertThatThrownBy(() -> service.upsert(bad, 60))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_GOAL);
        }
    }

    @Test
    @DisplayName("upsert - 비중이 음수면 INVALID_GOAL")
    void rejectsNegativeWeight() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);

            Map<AssetClass, BigDecimal> bad = new EnumMap<>(AssetClass.class);
            bad.put(AssetClass.STOCK, new BigDecimal("-0.2"));
            bad.put(AssetClass.BOND, new BigDecimal("1.2"));

            assertThatThrownBy(() -> service.upsert(bad, 60))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_GOAL);
        }
    }

    @Test
    @DisplayName("upsert - horizonMonths 0 이하는 INVALID_GOAL")
    void rejectsNonPositiveHorizon() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);

            assertThatThrownBy(() -> service.upsert(validAllocation(), 0))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_GOAL);
        }
    }

    @Test
    @DisplayName("upsert - 부동소수 오차 허용 (합계 0.9999, 1.0001 은 통과)")
    void allowsAllocationTolerance() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            when(goalRepository.findByUserId(1L)).thenReturn(Optional.empty());
            when(goalRepository.save(any(Goal.class))).thenAnswer(inv -> inv.getArgument(0));

            Map<AssetClass, BigDecimal> allocation = new EnumMap<>(AssetClass.class);
            allocation.put(AssetClass.STOCK, new BigDecimal("0.3333"));
            allocation.put(AssetClass.BOND,  new BigDecimal("0.3333"));
            allocation.put(AssetClass.CASH,  new BigDecimal("0.3333"));

            Goal saved = service.upsert(allocation, 60);
            assertThat(saved.getHorizonMonths()).isEqualTo(60);
        }
    }

    @Test
    @DisplayName("recommend - 성향 진단 없음이면 INVESTOR_PROFILE_NOT_FOUND")
    void recommendFailsWithoutProfile() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            when(investorProfileRepository.findByUserId(1L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.recommend())
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVESTOR_PROFILE_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("recommend - MODERATE 성향이면 riskScore 3 배분을 반환")
    void recommendModerate() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            InvestorProfile profile = InvestorProfile.builder()
                    .user(currentUser)
                    .totalScore(13)
                    .riskLevel(RiskLevel.MODERATE)
                    .answers("{}")
                    .assessedAt(java.time.Instant.now())
                    .build();
            when(investorProfileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));

            GoalService.Recommendation r = service.recommend();

            assertThat(r.riskLevel()).isEqualTo(RiskLevel.MODERATE);
            assertThat(r.riskScore()).isEqualTo(3);
            assertThat(r.horizonMonths()).isEqualTo(60);
            assertThat(r.targetAllocation().get(AssetClass.STOCK)).isEqualByComparingTo("0.55");
            assertThat(r.targetAllocation().get(AssetClass.BOND)).isEqualByComparingTo("0.25");
            assertThat(r.targetAllocation().get(AssetClass.COMMODITY)).isEqualByComparingTo("0.12");
            assertThat(r.targetAllocation().get(AssetClass.CASH)).isEqualByComparingTo("0.08");
        }
    }

    @Test
    @DisplayName("recommend(riskScore) - 성향 진단 없이도 고른 톤으로 추천한다")
    void recommendByRiskScoreWithoutProfile() {
        // Arrange — 가입 직후 온보딩. InvestorProfile 이 아직 없다.
        // Act
        GoalService.Recommendation r = service.recommend(4);

        // Assert
        assertThat(r.riskScore()).isEqualTo(4);
        assertThat(r.riskLevel()).isEqualTo(RiskLevel.AGGRESSIVE);
        assertThat(r.targetAllocation().get(AssetClass.STOCK)).isEqualByComparingTo("0.75");
        assertThat(r.targetAllocation().get(AssetClass.COMMODITY)).isEqualByComparingTo("0.05");
        verifyNoInteractions(investorProfileRepository);
    }

    @Test
    @DisplayName("recommend(riskScore) - 진단 경로와 같은 배분표를 본다")
    void recommendByRiskScoreMatchesProfilePath() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            InvestorProfile profile = InvestorProfile.builder()
                    .user(currentUser)
                    .totalScore(13)
                    .riskLevel(RiskLevel.MODERATE)
                    .answers("{}")
                    .assessedAt(java.time.Instant.now())
                    .build();
            when(investorProfileRepository.findByUserId(1L)).thenReturn(Optional.of(profile));

            GoalService.Recommendation byProfile = service.recommend();
            GoalService.Recommendation byScore = service.recommend(RiskLevel.MODERATE.toRiskScore());

            assertThat(byScore.targetAllocation()).isEqualTo(byProfile.targetAllocation());
        }
    }

    @Test
    @DisplayName("recommend(riskScore) - 범위를 벗어나면 INVALID_GOAL")
    void recommendRejectsRiskScoreOutOfRange() {
        assertThatThrownBy(() -> service.recommend(0))
                .isInstanceOf(BizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_GOAL);
        assertThatThrownBy(() -> service.recommend(6))
                .isInstanceOf(BizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_GOAL);
    }

    private static Map<AssetClass, BigDecimal> validAllocation() {
        Map<AssetClass, BigDecimal> m = new EnumMap<>(AssetClass.class);
        m.put(AssetClass.STOCK, new BigDecimal("0.6"));
        m.put(AssetClass.BOND, new BigDecimal("0.4"));
        return m;
    }
}
