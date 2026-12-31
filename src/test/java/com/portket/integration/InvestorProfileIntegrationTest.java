package com.portket.integration;

import com.portket.app.constant.RiskLevel;
import com.portket.app.constant.RiskQuestion;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.domain.User;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.app.repository.UserRepository;
import com.portket.app.service.RiskAssessmentService;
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

import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("투자자 성향 진단 통합 테스트 (온보딩 플로우)")
class InvestorProfileIntegrationTest {

    @Autowired private RiskAssessmentService riskAssessmentService;
    @Autowired private InvestorProfileRepository investorProfileRepository;
    @Autowired private UserRepository userRepository;

    private User testUser;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
    }

    @Test
    @DisplayName("신규 사용자 - 프로필 없음 → existsByUserId=false (onboarding 필요)")
    void newUserHasNoProfile() {
        boolean completed = investorProfileRepository.existsByUserId(testUser.getId());
        assertThat(completed).isFalse();
    }

    @Test
    @DisplayName("최초 제출 → 프로필 생성 → existsByUserId=true")
    void submitCreatesProfile() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InvestorProfile saved = riskAssessmentService.assess(answers(2, 3, 2, 3, 2)); // 12 -> MODERATE

            assertThat(saved.getId()).isNotNull();
            assertThat(saved.getTotalScore()).isEqualTo(12);
            assertThat(saved.getRiskLevel()).isEqualTo(RiskLevel.MODERATE);
            assertThat(investorProfileRepository.existsByUserId(testUser.getId())).isTrue();
        }
    }

    @Test
    @DisplayName("재평가 - 동일 user_id 에 대해 UPSERT (같은 row 유지, 이력 미보존)")
    void reassessmentUpdatesSameRow() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InvestorProfile first = riskAssessmentService.assess(answers(1, 1, 1, 1, 1)); // 5 -> CONSERVATIVE
            Long firstId = first.getId();

            InvestorProfile second = riskAssessmentService.assess(answers(4, 4, 4, 4, 4)); // 20 -> AGGRESSIVE

            assertThat(second.getId()).isEqualTo(firstId);
            assertThat(second.getTotalScore()).isEqualTo(20);
            assertThat(second.getRiskLevel()).isEqualTo(RiskLevel.AGGRESSIVE);
            assertThat(investorProfileRepository.count()).isEqualTo(
                    investorProfileRepository.findAll().stream()
                            .filter(p -> p.getUser().getId().equals(testUser.getId()))
                            .count());
        }
    }

    @Test
    @DisplayName("프로필 조회 - 미진단 시 INVESTOR_PROFILE_NOT_FOUND 예외")
    void getCurrentProfileNotFound() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            assertThatThrownBy(() -> riskAssessmentService.getCurrentProfile())
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVESTOR_PROFILE_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("프로필 조회 - 진단 후 정상 반환 + answers JSONB 왕복")
    void getCurrentProfileAfterAssessment() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            riskAssessmentService.assess(answers(3, 2, 4, 3, 2)); // 14

            InvestorProfile loaded = riskAssessmentService.getCurrentProfile();
            Map<RiskQuestion, Integer> parsed = riskAssessmentService.parseAnswers(loaded.getAnswers());

            assertThat(loaded.getTotalScore()).isEqualTo(14);
            assertThat(loaded.getRiskLevel()).isEqualTo(RiskLevel.MODERATE);
            assertThat(parsed)
                    .containsEntry(RiskQuestion.AGE, 3)
                    .containsEntry(RiskQuestion.EXPERIENCE, 2)
                    .containsEntry(RiskQuestion.HORIZON, 4)
                    .containsEntry(RiskQuestion.LOSS_TOLERANCE, 3)
                    .containsEntry(RiskQuestion.ASSET_RATIO, 2);
        }
    }

    private Map<RiskQuestion, Integer> answers(int age, int exp, int horizon, int loss, int ratio) {
        Map<RiskQuestion, Integer> m = new EnumMap<>(RiskQuestion.class);
        m.put(RiskQuestion.AGE, age);
        m.put(RiskQuestion.EXPERIENCE, exp);
        m.put(RiskQuestion.HORIZON, horizon);
        m.put(RiskQuestion.LOSS_TOLERANCE, loss);
        m.put(RiskQuestion.ASSET_RATIO, ratio);
        return m;
    }
}
