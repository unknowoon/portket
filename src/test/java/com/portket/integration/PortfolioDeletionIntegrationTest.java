package com.portket.integration;

import com.portket.app.constant.ComponentType;
import com.portket.app.constant.Currency;
import com.portket.app.constant.DividendSource;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.dto.TransactionInput;
import com.portket.app.repository.*;
import com.portket.app.service.PortfolioService;
import com.portket.app.service.RebalanceProposalService;
import com.portket.app.service.TransactionService;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.TestDataBuilder;
import com.portket.util.system.SecurityUtils;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("포트폴리오 삭제 데이터 보존 통합 테스트")
class PortfolioDeletionIntegrationTest {

    @Autowired private PortfolioService portfolioService;
    @Autowired private TransactionService transactionService;
    @Autowired private RebalanceProposalService proposalService;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private GoalRepository goalRepository;
    @Autowired private FinancialGoalRepository financialGoalRepository;
    @Autowired private DividendRepository dividendRepository;
    @Autowired private RebalanceProposalRepository proposalRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;
    @Autowired private EntityManager entityManager;

    private User user;
    private Instrument instrument;
    private Portfolio portfolio;

    @BeforeEach
    void setUp() {
        user = userRepository.save(TestDataBuilder.createUser());
        instrument = instrumentRepository.save(TestDataBuilder.createInstrument(
                "DELETE", "Deletion test", new BigDecimal("150")));

        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Deletion test")
                    .components(List.of(PortfolioComponentRequest.builder()
                            .componentType(ComponentType.INSTRUMENT)
                            .name(instrument.getTicker()).weight(new BigDecimal("100")).build()))
                    .build());
        }
        portfolio = portfolioRepository.findByUserAndName(user, "Deletion test").orElseThrow();
    }

    @Test
    @DisplayName("매수·매도·진단 후 거래를 모두 삭제하면 0수량 행과 빈 포트폴리오만 삭제한다")
    void deleteAfterRemovingTrades_CleansZeroHoldingAndPreservesOtherPortfolios() {
        Portfolio other = portfolioRepository.save(TestDataBuilder.createPortfolio(user));
        saveTrade(other, TransactionType.BUY, "3", "450");
        Holding otherHolding = holdingRepository.findByPortfolioAndInstrument(other, instrument).orElseThrow();
        Long otherTransactionId = transactions(other).get(0).getId();
        User otherUser = userRepository.save(TestDataBuilder.createUser());
        Portfolio sameName = portfolioRepository.save(Portfolio.builder()
                .user(otherUser).name(portfolio.getName()).build());
        Holding otherUserZero = holdingRepository.save(TestDataBuilder.createHolding(
                sameName, instrument, BigDecimal.ZERO, BigDecimal.ZERO));
        Goal globalGoal = goalRepository.save(Goal.builder().user(user)
                .targetAllocation("{\"STOCK\":1.00}").horizonMonths(12).build());
        FinancialGoal otherGoal = financialGoalRepository.save(financialGoal(other));
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, BigDecimal.ONE);

        saveTrade(portfolio, TransactionType.BUY, "10", "1500");
        saveTrade(portfolio, TransactionType.SELL, "2", "300");
        List<Transaction> trades = transactions(portfolio);
        assertThat(trades).hasSize(2);
        Long zeroHoldingId = holdingRepository.findByPortfolioAndInstrument(portfolio, instrument)
                .orElseThrow().getId();

        Long proposalId;
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            proposalId = proposalService.create(RebalancingInput.builder()
                    .portfolioId(portfolio.getId()).build()).getId();
            transactionService.delete(trades.get(1).getId());
            transactionService.delete(trades.get(0).getId());

            assertThat(transactions(portfolio)).isEmpty();
            assertThat(holdingRepository.findById(zeroHoldingId).orElseThrow().getQuantity())
                    .isEqualByComparingTo(BigDecimal.ZERO);
            portfolioService.deletePortfolio(portfolio.getName());
        }

        entityManager.clear();
        assertThat(portfolioRepository.findById(portfolio.getId())).isEmpty();
        assertThat(holdingRepository.findById(zeroHoldingId)).isEmpty();
        assertThat(proposalRepository.findById(proposalId)).isEmpty();
        assertThat(portfolioRepository.findById(other.getId())).isPresent();
        assertThat(holdingRepository.findById(otherHolding.getId()).orElseThrow().getQuantity())
                .isEqualByComparingTo("3");
        assertThat(transactionRepository.findById(otherTransactionId)).isPresent();
        assertThat(portfolioRepository.findById(sameName.getId())).isPresent();
        assertThat(holdingRepository.findById(otherUserZero.getId())).isPresent();
        assertThat(goalRepository.findById(globalGoal.getId())).isPresent();
        assertThat(financialGoalRepository.findById(otherGoal.getId())).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0001", "-1"})
    @DisplayName("0이 아닌 보유 수량은 거래가 없어도 보존하고 삭제를 거절한다")
    void deleteWithNonZeroHolding_RejectsAndPreservesQuantity(String quantity) {
        Holding holding = holdingRepository.save(TestDataBuilder.createHolding(
                portfolio, instrument, new BigDecimal(quantity), new BigDecimal("150")));

        assertDeleteRejected("보유 수량");

        assertThat(holdingRepository.findById(holding.getId()).orElseThrow().getQuantity())
                .isEqualByComparingTo(quantity);
    }

    @Test
    @DisplayName("전량 매도한 포트폴리오도 거래 내역이 남으면 삭제하지 않는다")
    void deleteFullySoldPortfolio_PreservesTradeHistoryAndZeroHolding() {
        saveTrade(portfolio, TransactionType.BUY, "10", "1500");
        saveTrade(portfolio, TransactionType.SELL, "10", "1600");
        Long holdingId = holdingRepository.findByPortfolioAndInstrument(portfolio, instrument)
                .orElseThrow().getId();
        List<Long> tradeIds = transactions(portfolio).stream().map(Transaction::getId).toList();

        assertDeleteRejected("거래 내역");

        assertThat(transactionRepository.findAllById(tradeIds)).hasSize(2);
        assertThat(holdingRepository.findById(holdingId).orElseThrow().getQuantity())
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("배분 목표가 연결되어 있으면 목표와 0수량 행을 보존한다")
    void deleteWithAllocationGoal_PreservesGoalAndZeroHolding() {
        Long holdingId = saveZeroHolding().getId();
        Goal goal = goalRepository.save(Goal.builder().user(user).portfolio(portfolio)
                .targetAllocation("{\"STOCK\":1.00}").horizonMonths(12).build());

        assertDeleteRejected("목표");

        assertThat(goalRepository.findById(goal.getId())).isPresent();
        assertThat(holdingRepository.findById(holdingId)).isPresent();
    }

    @Test
    @DisplayName("금액 목표가 연결되어 있으면 목표와 0수량 행을 보존한다")
    void deleteWithFinancialGoal_PreservesGoalAndZeroHolding() {
        Long holdingId = saveZeroHolding().getId();
        FinancialGoal goal = financialGoalRepository.save(financialGoal(portfolio));

        assertDeleteRejected("목표");

        assertThat(financialGoalRepository.findById(goal.getId())).isPresent();
        assertThat(holdingRepository.findById(holdingId)).isPresent();
    }

    @Test
    @DisplayName("배당 내역이 연결되어 있으면 내역과 0수량 행을 보존한다")
    void deleteWithDividend_PreservesDividendAndZeroHolding() {
        Long holdingId = saveZeroHolding().getId();
        Dividend dividend = dividendRepository.save(Dividend.builder()
                .user(user).portfolio(portfolio).instrument(instrument).payDate(LocalDate.now())
                .amountPerShare(BigDecimal.ONE).currency(Currency.USD)
                .shares(new BigDecimal("10")).totalAmount(new BigDecimal("10"))
                .source(DividendSource.USER).build());

        assertDeleteRejected("배당 내역");

        assertThat(dividendRepository.findById(dividend.getId())).isPresent();
        assertThat(holdingRepository.findById(holdingId)).isPresent();
    }

    private void assertDeleteRejected(String reason) {
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            assertThatThrownBy(() -> portfolioService.deletePortfolio(portfolio.getName()))
                    .isInstanceOfSatisfying(BizException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST);
                        assertThat(e.getErrorCode().getHttpStatus().value()).isEqualTo(400);
                        assertThat(e.getAdditionalMessage()).contains(reason);
                    });
        }
        entityManager.flush();
        entityManager.clear();
        assertThat(portfolioRepository.findById(portfolio.getId())).isPresent();
    }

    private Holding saveZeroHolding() {
        return holdingRepository.save(TestDataBuilder.createHolding(
                portfolio, instrument, BigDecimal.ZERO, BigDecimal.ZERO));
    }

    private FinancialGoal financialGoal(Portfolio targetPortfolio) {
        return FinancialGoal.builder().user(user).portfolio(targetPortfolio).name("Keep goal")
                .targetAmount(new BigDecimal("1000000")).currency(Currency.KRW)
                .deadline(LocalDate.now().plusYears(1)).build();
    }

    private void saveTrade(Portfolio targetPortfolio, TransactionType type, String quantity, String amount) {
        transactionService.save(TransactionInput.builder().portfolioName(targetPortfolio.getName())
                .ticker(instrument.getTicker()).transactionType(type).quantity(new BigDecimal(quantity))
                .amount(new BigDecimal(amount)).transactionDate(LocalDate.now()).build(), user);
    }

    private List<Transaction> transactions(Portfolio targetPortfolio) {
        return transactionRepository.findByUserAndPortfolioAndInstrumentOrderByTransactionDateAscIdAsc(
                user, targetPortfolio, instrument);
    }
}
