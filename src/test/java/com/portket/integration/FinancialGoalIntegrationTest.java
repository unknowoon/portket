package com.portket.integration;

import com.portket.app.constant.Currency;
import com.portket.app.domain.FinancialGoal;
import com.portket.app.domain.User;
import com.portket.app.dto.FinancialGoalInput;
import com.portket.app.dto.FinancialGoalOutput;
import com.portket.app.repository.FinancialGoalRepository;
import com.portket.app.repository.UserRepository;
import com.portket.app.service.FinancialGoalService;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.TestDataBuilder;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("FinancialGoal 통합 테스트")
class FinancialGoalIntegrationTest {

    @Autowired private FinancialGoalService service;
    @Autowired private FinancialGoalRepository repository;
    @Autowired private UserRepository userRepository;

    private User userA;
    private User userB;

    @BeforeEach
    void setUp() {
        userA = userRepository.saveAndFlush(TestDataBuilder.createUser());
        userB = userRepository.saveAndFlush(TestDataBuilder.createUser());
    }

    @AfterEach
    void cleanUp() {
        repository.findByUserIdOrderByDeadlineAsc(userA.getId()).forEach(repository::delete);
        repository.findByUserIdOrderByDeadlineAsc(userB.getId()).forEach(repository::delete);
        repository.flush();
        userRepository.delete(userA);
        userRepository.delete(userB);
        userRepository.flush();
    }

    @Test
    @DisplayName("CRUD 전 흐름 — create → list → update → delete")
    void crudHappyPath() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userA);

            FinancialGoalOutput created = service.create(input("retire-A", new BigDecimal("100000000")));
            assertThat(created.getId()).isNotNull();

            assertThat(service.list()).extracting(FinancialGoalOutput::getName).containsExactly("retire-A");

            FinancialGoalOutput updated = service.update(created.getId(),
                    input("retire-A", new BigDecimal("200000000")));
            assertThat(updated.getTargetAmount()).isEqualByComparingTo("200000000");

            service.delete(created.getId());
            assertThat(service.list()).isEmpty();
        }
    }

    @Test
    @DisplayName("DB 제약 — 같은 user 같은 name 두 번 saveAndFlush 시 DataIntegrityViolation")
    void dbUnique_userIdAndName() {
        FinancialGoal g1 = FinancialGoal.builder()
                .user(userA).name("dup").targetAmount(new BigDecimal("100"))
                .currency(Currency.KRW).deadline(LocalDate.now().plusYears(1))
                .build();
        repository.saveAndFlush(g1);

        FinancialGoal g2 = FinancialGoal.builder()
                .user(userA).name("dup").targetAmount(new BigDecimal("200"))
                .currency(Currency.KRW).deadline(LocalDate.now().plusYears(1))
                .build();

        assertThatThrownBy(() -> repository.saveAndFlush(g2))
                .as("uq_financial_goal_user_name 누락")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Cross-user 격리 — userB 의 goal 을 userA 가 get/update/delete 시도해도 NOT_FOUND")
    void crossUser_denied() {
        FinancialGoal bGoal = repository.saveAndFlush(FinancialGoal.builder()
                .user(userB).name("b-goal").targetAmount(new BigDecimal("500"))
                .currency(Currency.KRW).deadline(LocalDate.now().plusYears(1)).build());

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userA);

            assertThatThrownBy(() -> service.get(bGoal.getId()))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);

            assertThatThrownBy(() -> service.update(bGoal.getId(), input("anything", new BigDecimal("1"))))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);

            assertThatThrownBy(() -> service.delete(bGoal.getId()))
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);

            // userA 의 list 에는 userB 의 goal 이 보이지 않아야 함
            List<FinancialGoalOutput> aList = service.list();
            assertThat(aList).isEmpty();
        }
    }

    @Test
    @DisplayName("DB CHECK 제약 — target_amount = 0 시 DataIntegrityViolation")
    void dbCheck_targetAmountPositive() {
        FinancialGoal g = FinancialGoal.builder()
                .user(userA).name("zero-target").targetAmount(BigDecimal.ZERO)
                .currency(Currency.KRW).deadline(LocalDate.now().plusYears(1)).build();

        assertThatThrownBy(() -> repository.saveAndFlush(g))
                .as("CHECK (target_amount > 0) 누락")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private FinancialGoalInput input(String name, BigDecimal targetAmount) {
        return FinancialGoalInput.builder()
                .name(name)
                .targetAmount(targetAmount)
                .currency(Currency.KRW)
                .deadline(LocalDate.now().plusYears(5))
                .monthlyPlan(new BigDecimal("500000"))
                .build();
    }
}
