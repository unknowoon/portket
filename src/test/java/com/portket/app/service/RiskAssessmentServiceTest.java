package com.portket.app.service;

import com.portket.app.constant.RiskLevel;
import com.portket.app.constant.RiskQuestion;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.domain.User;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("RiskAssessmentService 테스트")
class RiskAssessmentServiceTest {

    @Mock
    private InvestorProfileRepository investorProfileRepository;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks
    private RiskAssessmentService service;

    private User currentUser;

    @BeforeEach
    void setUp() {
        currentUser = User.builder().id(1L).email("test@example.com").name("홍길동").build();
    }

    @Test
    @DisplayName("RiskLevel.fromScore - 경계값 10/11, 15/16 및 5/20")
    void riskLevelBoundary() {
        assertThat(RiskLevel.fromScore(5)).isEqualTo(RiskLevel.CONSERVATIVE);
        assertThat(RiskLevel.fromScore(10)).isEqualTo(RiskLevel.CONSERVATIVE);
        assertThat(RiskLevel.fromScore(11)).isEqualTo(RiskLevel.MODERATE);
        assertThat(RiskLevel.fromScore(15)).isEqualTo(RiskLevel.MODERATE);
        assertThat(RiskLevel.fromScore(16)).isEqualTo(RiskLevel.AGGRESSIVE);
        assertThat(RiskLevel.fromScore(20)).isEqualTo(RiskLevel.AGGRESSIVE);
    }

    @Test
    @DisplayName("RiskLevel.fromScore - 범위 밖이면 예외")
    void riskLevelOutOfRange() {
        assertThatThrownBy(() -> RiskLevel.fromScore(4)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RiskLevel.fromScore(21)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("최초 제출 - 새 프로필 생성, 총점·등급 정확")
    void assessCreatesProfile() {
        Map<RiskQuestion, Integer> answers = answersWithAllValue(3); // 3*5 = 15 -> MODERATE
        when(investorProfileRepository.findByUserId(currentUser.getId())).thenReturn(Optional.empty());
        when(investorProfileRepository.save(any(InvestorProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);

            InvestorProfile result = service.assess(answers);

            assertThat(result.getTotalScore()).isEqualTo(15);
            assertThat(result.getRiskLevel()).isEqualTo(RiskLevel.MODERATE);
            assertThat(result.getAnswers()).contains("\"AGE\":3").contains("\"EXPERIENCE\":3");
            assertThat(result.getUser()).isEqualTo(currentUser);
            verify(investorProfileRepository).save(any(InvestorProfile.class));
        }
    }

    @Test
    @DisplayName("재평가 - 기존 프로필 UPDATE, 같은 row 유지")
    void assessUpdatesExisting() {
        InvestorProfile existing = InvestorProfile.builder()
                .id(100L)
                .user(currentUser)
                .totalScore(7)
                .riskLevel(RiskLevel.CONSERVATIVE)
                .answers("{}")
                .build();
        Map<RiskQuestion, Integer> answers = answersWithAllValue(4); // 4*5 = 20 -> AGGRESSIVE

        when(investorProfileRepository.findByUserId(currentUser.getId())).thenReturn(Optional.of(existing));
        when(investorProfileRepository.save(any(InvestorProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);

            InvestorProfile result = service.assess(answers);

            assertThat(result.getId()).isEqualTo(100L);
            assertThat(result.getTotalScore()).isEqualTo(20);
            assertThat(result.getRiskLevel()).isEqualTo(RiskLevel.AGGRESSIVE);
        }
    }

    @Test
    @DisplayName("답변 누락 - 예외")
    void assessMissingAnswer() {
        Map<RiskQuestion, Integer> partial = new EnumMap<>(RiskQuestion.class);
        partial.put(RiskQuestion.AGE, 3);
        partial.put(RiskQuestion.EXPERIENCE, 3);
        // HORIZON, LOSS_TOLERANCE, ASSET_RATIO 누락

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            assertThatThrownBy(() -> service.assess(partial))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_RISK_ANSWERS);
        }
    }

    @Test
    @DisplayName("답변 점수 범위 밖 - 예외")
    void assessOutOfRangeScore() {
        Map<RiskQuestion, Integer> answers = answersWithAllValue(3);
        answers.put(RiskQuestion.AGE, 5); // 4 초과

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            assertThatThrownBy(() -> service.assess(answers))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_RISK_ANSWERS);
        }
    }

    @Test
    @DisplayName("현재 프로필 조회 - 없으면 예외")
    void getCurrentProfileNotFound() {
        when(investorProfileRepository.findByUserId(currentUser.getId())).thenReturn(Optional.empty());

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(currentUser);
            assertThatThrownBy(() -> service.getCurrentProfile())
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVESTOR_PROFILE_NOT_FOUND);
        }
    }

    private Map<RiskQuestion, Integer> answersWithAllValue(int v) {
        Map<RiskQuestion, Integer> m = new EnumMap<>(RiskQuestion.class);
        for (RiskQuestion q : RiskQuestion.values()) m.put(q, v);
        return m;
    }
}
