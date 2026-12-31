package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.FinancialGoal;
import com.portket.app.domain.User;
import com.portket.app.dto.FinancialGoalInput;
import com.portket.app.repository.FinancialGoalRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("FinancialGoalService - CRUD + 입력 검증")
class FinancialGoalServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 4, 27);

    private FinancialGoalRepository repo;
    private PortfolioRepository portfolioRepo;
    private FinancialGoalService service;
    private User user;

    @BeforeEach
    void setUp() {
        repo = mock(FinancialGoalRepository.class);
        portfolioRepo = mock(PortfolioRepository.class);
        Clock fixed = Clock.fixed(
                TODAY.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
                ZoneId.of("Asia/Seoul"));
        service = new FinancialGoalService(repo, portfolioRepo, fixed);
        user = User.builder().id(1L).email("t@example.com").name("t").build();
    }

    @Test
    @DisplayName("create - targetAmount <= 0 이면 INVALID_INPUT")
    void create_rejectsNonPositiveTargetAmount() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);

            FinancialGoalInput in = baseInput().toBuilder().targetAmount(BigDecimal.ZERO).build();
            assertThatThrownBy(() -> service.create(in))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT);
        }
    }

    @Test
    @DisplayName("create - deadline 이 today 이전이면 INVALID_INPUT")
    void create_rejectsPastDeadline() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);

            FinancialGoalInput in = baseInput().toBuilder().deadline(TODAY.minusDays(1)).build();
            assertThatThrownBy(() -> service.create(in))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT);
        }
    }

    @Test
    @DisplayName("create - deadline 이 today 이면 통과")
    void create_allowsTodayDeadline() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            when(repo.findByUserIdAndName(eq(1L), any())).thenReturn(Optional.empty());
            when(repo.save(any(FinancialGoal.class))).thenAnswer(inv -> inv.getArgument(0));

            FinancialGoalInput in = baseInput().toBuilder().deadline(TODAY).build();
            assertThat(service.create(in).getDeadline()).isEqualTo(TODAY);
        }
    }

    @Test
    @DisplayName("create - 같은 user 같은 name 이면 INVALID_INPUT")
    void create_rejectsDuplicateName() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            FinancialGoal existing = FinancialGoal.builder().id(99L).name("retire").build();
            when(repo.findByUserIdAndName(eq(1L), eq("retire"))).thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> service.create(baseInput()))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT);
        }
    }

    @Test
    @DisplayName("get - 다른 user 의 id 로 조회 시 NOT_FOUND")
    void get_crossUserDenied() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            when(repo.findByIdAndUserId(eq(99L), eq(1L))).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.get(99L))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);
        }
    }

    @Test
    @DisplayName("update - 이름을 자기 자신과 같은 값으로 두면 dup 검증 우회")
    void update_sameName_skipsDupCheck() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            FinancialGoal existing = FinancialGoal.builder()
                    .id(10L).user(user).name("retire")
                    .targetAmount(new BigDecimal("100000000"))
                    .currency(Currency.KRW)
                    .deadline(TODAY.plusYears(10))
                    .build();
            when(repo.findByIdAndUserId(eq(10L), eq(1L))).thenReturn(Optional.of(existing));

            service.update(10L, baseInput());
            // 같은 name 이므로 findByUserIdAndName 호출 없음
            verify(repo, never()).findByUserIdAndName(any(), any());
        }
    }

    private FinancialGoalInput baseInput() {
        return FinancialGoalInput.builder()
                .name("retire")
                .targetAmount(new BigDecimal("100000000"))
                .currency(Currency.KRW)
                .deadline(TODAY.plusYears(10))
                .monthlyPlan(new BigDecimal("500000"))
                .build();
    }
}
