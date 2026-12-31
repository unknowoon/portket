package com.portket.integration;

import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.TransactionInput;
import com.portket.app.repository.*;
import com.portket.app.service.TransactionService;
import com.portket.exception.BizException;
import com.portket.util.TestDataBuilder;
import com.portket.util.TestHelper;
import com.portket.util.system.SecurityUtils;
import jakarta.persistence.EntityManager;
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
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("거래 통합 테스트")
class TransactionIntegrationTest {

    @Autowired private TransactionService transactionService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private BalanceRepository balanceRepository;
    @Autowired private EntityManager entityManager;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument appleStock;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        testPortfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        appleStock = TestHelper.findOrCreateInstrument(instrumentRepository, "AAPL", "Apple Inc.", new BigDecimal("150.00"));
    }

    @Test
    @DisplayName("매수 거래 생성 → 홀딩 자동 갱신")
    void save_BuyTransaction_CreatesHolding() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            TransactionInput input = TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.BUY)
                    .quantity(new BigDecimal("10"))
                    .amount(new BigDecimal("1500.00"))
                    .transactionDate(LocalDate.now())
                    .build();

            transactionService.save(input);

            // 거래 생성 확인
            List<Transaction> transactions = transactionRepository.findByUserAndInstrumentIn(testUser, List.of(appleStock));
            assertThat(transactions).hasSizeGreaterThanOrEqualTo(1);
            assertThat(transactions.get(0).getTransactionType()).isEqualTo(TransactionType.BUY);
            assertThat(transactions.get(0).getQuantity()).isEqualByComparingTo("10");
            assertThat(transactions.get(0).getPortfolio().getId()).isEqualTo(testPortfolio.getId());

            // 홀딩 자동 생성 확인
            Holding holding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(holding.getQuantity()).isEqualByComparingTo("10");
            assertThat(holding.getAveragePrice()).isEqualByComparingTo("150.00");

            // 밸런스 자동 생성 확인
            Balance balance = balanceRepository.findByInstrumentAndUser(appleStock, testUser)
                    .orElseThrow();
            assertThat(balance.getQuantity()).isEqualByComparingTo("10");
        }
    }

    @Test
    @DisplayName("매수 후 매도 → 홀딩 수량 감소")
    void save_BuyThenSell_DecreasesHolding() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 매수
            transactionService.save(TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.BUY)
                    .quantity(new BigDecimal("10"))
                    .amount(new BigDecimal("1500.00"))
                    .transactionDate(LocalDate.now())
                    .build());

            // 매도
            transactionService.save(TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.SELL)
                    .quantity(new BigDecimal("4"))
                    .amount(new BigDecimal("640.00"))
                    .transactionDate(LocalDate.now())
                    .build());

            assertThat(transactionRepository.findByUserAndInstrumentIn(testUser, List.of(appleStock))).hasSizeGreaterThanOrEqualTo(2);

            Holding holding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(holding.getQuantity()).isEqualByComparingTo("6");
        }
    }

    @Test
    @DisplayName("복수 매수 → 평단가 계산")
    void save_MultipleBuys_CalculatesAveragePrice() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 1차 매수: 10주 @ 100
            transactionService.save(TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.BUY)
                    .quantity(new BigDecimal("10"))
                    .amount(new BigDecimal("1000.00"))
                    .transactionDate(LocalDate.now())
                    .build());

            // 2차 매수: 10주 @ 200
            transactionService.save(TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.BUY)
                    .quantity(new BigDecimal("10"))
                    .amount(new BigDecimal("2000.00"))
                    .transactionDate(LocalDate.now())
                    .build());

            Holding holding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(holding.getQuantity()).isEqualByComparingTo("20");
            // (1000 + 2000) / 20 = 150
            assertThat(holding.getAveragePrice()).isEqualByComparingTo("150.00");
        }
    }

    @Test
    @DisplayName("거래 삭제 - 본인 거래만 삭제 가능")
    void delete_OwnTransaction() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            transactionService.save(TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.BUY)
                    .quantity(new BigDecimal("10"))
                    .amount(new BigDecimal("1500.00"))
                    .transactionDate(LocalDate.now())
                    .build());

            Transaction tx = transactionRepository.findByUserAndInstrumentIn(testUser, List.of(appleStock)).get(0);
            transactionService.delete(tx.getId());

            assertThat(transactionRepository.findByUserAndInstrumentIn(testUser, List.of(appleStock))).isEmpty();
        }
    }

    @Test
    @DisplayName("거래 삭제 - 타인 거래 삭제 시 예외")
    void delete_OtherUserTransaction_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            transactionService.save(TransactionInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .transactionType(TransactionType.BUY)
                    .quantity(new BigDecimal("10"))
                    .amount(new BigDecimal("1500.00"))
                    .transactionDate(LocalDate.now())
                    .build());

            Transaction tx = transactionRepository.findByUserAndInstrumentIn(testUser, List.of(appleStock)).get(0);

            // 다른 사용자로 전환
            User otherUser = userRepository.save(TestDataBuilder.createUser("other@example.com", "Other"));
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(otherUser);

            assertThatThrownBy(() -> transactionService.delete(tx.getId()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("다른 사용자");
        }
    }

    @Test
    @DisplayName("명시 사용자 거래 저장과 같은 종목의 포트폴리오별 삭제를 끝까지 격리한다")
    void delete_SameInstrumentInTwoPortfolios_OnlyUpdatesOwningHolding() {
        Portfolio other = portfolioRepository.save(Portfolio.builder()
                .user(testUser).name(testPortfolio.getName() + " retirement").build());
        // 웹 인증 문맥 없이 명시 사용자 경로가 Holding과 Balance까지 이어져야 한다.
        transactionService.save(buy(testPortfolio, "10", "1000"), testUser);
        transactionService.save(buy(other, "5", "1000"), testUser);
        transactionService.save(buy(testPortfolio, "2", "300"), testUser);

        List<Transaction> ownTransactions = transactionRepository
                .findByUserAndPortfolioAndInstrumentOrderByTransactionDateAscIdAsc(
                        testUser, testPortfolio, appleStock);
        assertThat(ownTransactions).hasSize(2);
        Long deletedId = ownTransactions.get(0).getId();
        Holding otherHolding = holdingRepository.findByPortfolioAndInstrument(other, appleStock).orElseThrow();

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            transactionService.delete(deletedId);
        }

        transactionRepository.flush();
        entityManager.clear();
        Holding ownHolding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock).orElseThrow();
        Balance balance = balanceRepository.findByInstrumentAndUser(appleStock, testUser).orElseThrow();
        otherHolding = holdingRepository.findByPortfolioAndInstrument(other, appleStock).orElseThrow();
        assertThat(ownHolding.getQuantity()).isEqualByComparingTo("2");
        assertThat(ownHolding.getAveragePrice()).isEqualByComparingTo("150");
        assertThat(otherHolding.getQuantity()).isEqualByComparingTo("5");
        assertThat(otherHolding.getAveragePrice()).isEqualByComparingTo("200");
        assertThat(balance.getQuantity()).isEqualByComparingTo("7");
        assertThat(balance.getAveragePrice()).isEqualByComparingTo("185.71");
        assertThat(transactionRepository.findById(deletedId)).isEmpty();
    }

    @Test
    @DisplayName("소속 불명 과거 거래가 있는 종목은 삭제로 기존 보유를 덮어쓰지 않는다")
    void delete_LegacyUnassignedHistory_PreservesTransactionsAndHoldings() {
        transactionService.save(buy(testPortfolio, "10", "1000"), testUser);
        Transaction current = transactionRepository
                .findByUserAndPortfolioAndInstrumentOrderByTransactionDateAscIdAsc(
                        testUser, testPortfolio, appleStock).get(0);
        Transaction legacy = transactionRepository.saveAndFlush(Transaction.builder()
                .user(testUser).instrument(appleStock).transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("5")).amount(new BigDecimal("500"))
                .transactionDate(LocalDate.now().minusDays(1)).build());

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            assertThatThrownBy(() -> transactionService.delete(current.getId())).isInstanceOf(BizException.class);
        }

        assertThat(transactionRepository.findById(current.getId())).isPresent();
        assertThat(transactionRepository.findById(legacy.getId())).isPresent();
        assertThat(holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock).orElseThrow().getQuantity())
                .isEqualByComparingTo("10");
        assertThat(balanceRepository.findByInstrumentAndUser(appleStock, testUser).orElseThrow().getQuantity())
                .isEqualByComparingTo("10");
    }

    private TransactionInput buy(Portfolio portfolio, String quantity, String amount) {
        return TransactionInput.builder().portfolioName(portfolio.getName()).ticker(appleStock.getTicker())
                .transactionType(TransactionType.BUY).quantity(new BigDecimal(quantity)).amount(new BigDecimal(amount))
                .transactionDate(LocalDate.now()).build();
    }
}
