package com.portket.integration;

import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.Transaction;
import com.portket.app.domain.User;
import com.portket.app.dto.PortfolioOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.repository.*;
import com.portket.app.service.HoldingService;
import com.portket.app.service.PortfolioService;
import com.portket.app.service.TransactionService;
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
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

/**
 * 회귀 잠금 — 사용자 데이터 격리 (IDOR 방어).
 * userA 가 만든 자원을 userB 컨텍스트에서 접근 시 거부되어야 한다.
 * 모든 엔트리 포인트는 SecurityUtils.getCurrentUserOrThrow() 로 인증 사용자 추출 →
 * service 레이어가 소유자 검증. 이 테스트는 service 레이어를 직접 호출해 회귀를 잠근다.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("사용자 격리 (IDOR 방어)")
class UserIsolationIntegrationTest {

    @Autowired private PortfolioService portfolioService;
    @Autowired private HoldingService holdingService;
    @Autowired private TransactionService transactionService;

    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;

    private User userA;
    private User userB;
    private Portfolio aPortfolio;
    private Transaction aTransaction;

    @BeforeEach
    void setUp() {
        userA = userRepository.save(TestDataBuilder.createUser("isoA-" + System.nanoTime() + "@test", "User A"));
        userB = userRepository.save(TestDataBuilder.createUser("isoB-" + System.nanoTime() + "@test", "User B"));

        aPortfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(userA));

        Instrument inst = instrumentRepository.save(
                TestDataBuilder.createInstrument("AAPL", "Apple", new BigDecimal("100")));
        aTransaction = transactionRepository.save(Transaction.builder()
                .user(userA).portfolio(aPortfolio).instrument(inst)
                .transactionType(TransactionType.BUY).quantity(new BigDecimal("10"))
                .amount(new BigDecimal("1000")).transactionDate(LocalDate.now()).build());

        // TransactionService.delete 가 recalculate 시 환율을 참조할 수 있어 시드
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, BigDecimal.ONE);
    }

    @Test
    @DisplayName("Portfolio 조회 - userB가 userA의 포트폴리오 조회 시 빈 응답 (data=null, inqYn=false)")
    void portfolio_get_crossUserReturnsEmpty() {
        // PortfolioService.get 은 findByUserAndName(user, name) 으로 user 필터 적용 후
        // 미발견 시 null 반환. 예외가 아닌 빈 응답으로 격리.
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userB);

            DataResponse<PortfolioOutput> response = portfolioService.get(aPortfolio.getName());

            assertThat(response.getData())
                    .as("userB 컨텍스트에서 userA 의 portfolio 데이터가 누설되면 IDOR")
                    .isNull();
            assertThat(response.isInqYn())
                    .as("inqYn 은 미조회를 표시해야 함")
                    .isFalse();
        }
    }

    @Test
    @DisplayName("Portfolio 조회 - userA(소유자) 본인은 정상 조회")
    void portfolio_get_ownerAllowed() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userA);

            DataResponse<PortfolioOutput> response = portfolioService.get(aPortfolio.getName());

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getName()).isEqualTo(aPortfolio.getName());
        }
    }

    @Test
    @DisplayName("Portfolio 삭제 - userB가 userA의 포트폴리오 삭제 시 IllegalArgumentException")
    void portfolio_delete_crossUserDenied() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userB);

            assertThatThrownBy(() -> portfolioService.deletePortfolio(aPortfolio.getName()))
                    .as("userB 가 userA 의 portfolio 를 삭제 시 거부되어야 함")
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("Holding 조회 - userB가 userA의 포트폴리오 보유 종목 조회 시 IllegalArgumentException")
    void holding_list_crossUserDenied() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userB);

            assertThatThrownBy(() -> holdingService.list(aPortfolio.getName()))
                    .as("userB 가 userA 의 portfolio holding 조회 시 거부되어야 함")
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    @DisplayName("Transaction 삭제 - userB가 userA의 거래 ID 삭제 시 IllegalArgumentException")
    void transaction_delete_crossUserDenied() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userB);

            assertThatThrownBy(() -> transactionService.delete(aTransaction.getId()))
                    .as("userB 가 userA 의 transaction 을 id 로 삭제 시 거부되어야 함 — IDOR 방어 핵심")
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("다른 사용자");
        }
    }

    @Test
    @DisplayName("Transaction 삭제 - userA(소유자) 본인은 정상 삭제")
    void transaction_delete_ownerAllowed() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(userA);

            // 본인 거래는 예외 없이 삭제되어야 함
            transactionService.delete(aTransaction.getId());
            assertThat(transactionRepository.findById(aTransaction.getId())).isEmpty();
        }
    }
}
