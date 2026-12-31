package com.portket.integration;

import com.portket.app.domain.*;
import com.portket.app.dto.RebalanceProposalOutput;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.dto.RebalancingOutput;
import com.portket.app.repository.*;
import com.portket.app.service.RebalanceProposalService;
import com.portket.app.service.RebalancingService;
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
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("리밸런싱 통합 테스트")
class RebalancingIntegrationTest {

    @Autowired private RebalancingService rebalancingService;
    @Autowired private RebalanceProposalService rebalanceProposalService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private RebalancePolicyRepository rebalancePolicyRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument appleStock;
    private Instrument googleStock;
    private Instrument msftStock;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        testPortfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));

        // 리밸런싱은 전면 KRW 환산 — 테스트 종목이 USD 기본이므로 USDKRW=1.0 시드로
        // native 기대치(3500 등)를 그대로 보존한다. 미시드 시 전 종목 NO_FX → 추천 거부.
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, BigDecimal.ONE);

        appleStock = instrumentRepository.save(
                TestDataBuilder.createInstrument("AAPL", "Apple Inc.", new BigDecimal("150.00")));
        googleStock = instrumentRepository.save(
                TestDataBuilder.createInstrument("GOOGL", "Google Inc.", new BigDecimal("2000.00")));
        msftStock = instrumentRepository.save(
                TestDataBuilder.createInstrument("MSFT", "Microsoft Corp.", new BigDecimal("300.00")));

        PortfolioInstrument pi1 = TestDataBuilder.createPortfolioInstrument(
                testPortfolio, appleStock, new BigDecimal("50"));
        PortfolioInstrument pi2 = TestDataBuilder.createPortfolioInstrument(
                testPortfolio, googleStock, new BigDecimal("30"));
        PortfolioInstrument pi3 = TestDataBuilder.createPortfolioInstrument(
                testPortfolio, msftStock, new BigDecimal("20"));
        testPortfolio.getPortfolioInstruments().addAll(List.of(pi1, pi2, pi3));
        portfolioRepository.save(testPortfolio);

        // 보유: AAPL 10주(=1500), GOOGL 1주(=2000), MSFT 0주 → portfolioValue = 3500
        holdingRepository.save(TestDataBuilder.createHolding(
                testPortfolio, appleStock, new BigDecimal("10"), new BigDecimal("140.00")));
        holdingRepository.save(TestDataBuilder.createHolding(
                testPortfolio, googleStock, new BigDecimal("1"), new BigDecimal("1900.00")));

        // 사용자가 저장한 종목별 편차와 정책을 함께 적용한다.
        // 명시적 정책으로 기본값 변경에 영향받지 않도록 고정한다.
        rebalancePolicyRepository.save(RebalancePolicy.builder()
                .portfolio(testPortfolio)
                .targetBand(new BigDecimal("5.00"))
                .driftThreshold(new BigDecimal("10.00"))
                .build());
    }

    @Test
    @DisplayName("포트폴리오 평가금액 3500 기준 리밸런싱 — AAPL 50%(1750) · GOOGL 30%(1050) · MSFT 20%(700)")
    void rebalancing_UsesPortfolioValue() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(testPortfolio.getId()).build());

            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("3500.00");

            RebalancingOutput.RebalancingItem apple = byTicker(result, appleStock.getTicker());
            assertThat(apple.getTargetValue()).isEqualByComparingTo("1750.00");
            assertThat(apple.getCurrentValue()).isEqualByComparingTo("1500.00");
            assertThat(apple.getAction()).isEqualTo("BUY");

            RebalancingOutput.RebalancingItem google = byTicker(result, googleStock.getTicker());
            assertThat(google.getTargetValue()).isEqualByComparingTo("1050.00");
            assertThat(google.getCurrentValue()).isEqualByComparingTo("2000.00");
            assertThat(google.getAction()).isEqualTo("SELL");

            RebalancingOutput.RebalancingItem msft = byTicker(result, msftStock.getTicker());
            assertThat(msft.getTargetValue()).isEqualByComparingTo("700.00");
            assertThat(msft.getCurrentValue()).isEqualByComparingTo("0.00");
            assertThat(msft.getAction()).isEqualTo("BUY");
        }
    }

    @Test
    @DisplayName("보유 자산이 없는 포트폴리오는 데이터 부족으로 진단 보류")
    void rebalancing_EmptyHoldings_Unavailable() {
        // 새 포트폴리오 만들고 holdings 없이 종목 비중만 등록
        Portfolio emptyPortfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        PortfolioInstrument pi = TestDataBuilder.createPortfolioInstrument(
                emptyPortfolio, appleStock, new BigDecimal("100"));
        emptyPortfolio.getPortfolioInstruments().add(pi);
        portfolioRepository.save(emptyPortfolio);

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(emptyPortfolio.getId()).build());
            assertThat(out.getAction()).isEqualTo("DATA_UNAVAILABLE");
            assertThat(out.isTradePlanAvailable()).isFalse();
        }
    }

    @Test
    @DisplayName("회귀 잠금: 리밸런싱 추천 계산은 transactions 테이블을 절대 변경하지 않는다")
    void rebalancingCalculation_DoesNotMutateTransactions() {
        long before = transactionRepository.count();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(testPortfolio.getId()).build());

            assertThat(transactionRepository.count())
                    .as("리밸런싱 계산은 추천만 산출하며 실거래 장부를 건드리면 안 된다")
                    .isEqualTo(before);
        }
    }

    @Test
    @DisplayName("회귀 잠금: POST /api/rebalance-proposals 도 transactions 를 절대 변경하지 않는다")
    void rebalanceProposalCreate_DoesNotMutateTransactions() {
        long before = transactionRepository.count();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalanceProposalOutput saved = rebalanceProposalService.create(
                    RebalancingInput.builder().portfolioId(testPortfolio.getId()).build());

            assertThat(saved.getId()).isNotNull();
            assertThat(saved.getItems()).isNotEmpty();
            assertThat(transactionRepository.count())
                    .as("추천 박제는 rebalance_proposals 에만 들어가야 하며 실거래 장부와 무관해야 한다")
                    .isEqualTo(before);
        }
    }

    @Test
    @DisplayName("매도 추천 — AAPL 200주(=30000) 과보유 시 SELL")
    void rebalancing_WithSellAction() {
        Holding appleHolding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock).orElseThrow();
        appleHolding.changeQuantityAndAveragePrice(new BigDecimal("200"), appleHolding.getAveragePrice());
        holdingRepository.save(appleHolding);

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(testPortfolio.getId()).build());

            // AAPL 200×150=30000, GOOGL 1×2000=2000 → portfolioValue 32000.
            // AAPL target 50% = 16000 < 현재 30000 → SELL
            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("32000.00");
            assertThat(byTicker(result, appleStock.getTicker()).getAction()).isEqualTo("SELL");
            assertThat(byTicker(result, appleStock.getTicker()).getRequiredQuantity()).isGreaterThan(BigDecimal.ZERO);
        }
    }

    private RebalancingOutput.RebalancingItem byTicker(RebalancingOutput out, String ticker) {
        return out.getItems().stream()
                .filter(i -> ticker.equals(i.getTicker()))
                .findFirst().orElseThrow();
    }
}
