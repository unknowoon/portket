package com.portket.integration;

import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.HoldingInput;
import com.portket.app.repository.*;
import com.portket.app.service.HoldingService;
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
import java.math.RoundingMode;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("홀딩 통합 테스트")
class HoldingIntegrationTest {

    @Autowired private HoldingService holdingService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument appleStock;
    private Instrument googleStock;

    @BeforeEach
    void setUp() {
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, new BigDecimal("1300"));
        testUser = userRepository.save(TestDataBuilder.createUser());
        testPortfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        appleStock = instrumentRepository.save(TestDataBuilder.createInstrument("AAPL", "Apple Inc.", new BigDecimal("150.00")));
        googleStock = instrumentRepository.save(TestDataBuilder.createInstrument("GOOGL", "Google Inc.", new BigDecimal("2000.00")));
    }

    @Test
    @DisplayName("매수 시 신규 홀딩 생성")
    void save_Buy_CreatesNewHolding() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            HoldingInput input = HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("140.00"))
                    .build();

            holdingService.save(input);

            Holding holding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(holding.getQuantity()).isEqualByComparingTo("10");
            assertThat(holding.getAveragePrice()).isEqualByComparingTo("140.00");
        }
    }

    @Test
    @DisplayName("추가 매수 시 평단가 재계산")
    void save_AdditionalBuy_RecalculatesAvgPrice() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 첫 매수
            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("100.00"))
                    .build());

            // 추가 매수
            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("200.00"))
                    .build());

            Holding holding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(holding.getQuantity()).isEqualByComparingTo("20");
            // 평균: (10*100 + 10*200) / 20 = 150
            assertThat(holding.getAveragePrice()).isEqualByComparingTo("150.00");
        }
    }

    @Test
    @DisplayName("매도 시 수량 감소")
    void save_Sell_DecreasesQuantity() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 매수
            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("150.00"))
                    .build());

            // 일부 매도
            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.SELL)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("3"))
                    .averagePrice(new BigDecimal("160.00"))
                    .build());

            Holding holding = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(holding.getQuantity()).isEqualByComparingTo("7");
        }
    }

    @Test
    @DisplayName("복수 종목 비중 합 = 100%")
    void save_MultipleInstruments_WeightSumIs100() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("150.00"))
                    .build());

            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(googleStock.getTicker())
                    .quantity(new BigDecimal("1"))
                    .averagePrice(new BigDecimal("2000.00"))
                    .build());

            List<Holding> holdings = holdingRepository.findByPortfolio(testPortfolio);
            assertThat(holdings).hasSize(2);

            BigDecimal weightSum = holdings.stream()
                    .map(Holding::getWeight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(weightSum).isEqualByComparingTo("100.00");
        }
    }

    @Test
    @DisplayName("비중 재계산 - 종목 추가 후 비중 변경")
    void recalculateWeight_AfterAddingInstrument() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // AAPL만 보유 → 100%
            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("150.00"))
                    .build());

            Holding appleOnly = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            assertThat(appleOnly.getWeight()).isEqualByComparingTo("100.00");

            // GOOGL 추가 → 비중 분배
            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(googleStock.getTicker())
                    .quantity(new BigDecimal("1"))
                    .averagePrice(new BigDecimal("2000.00"))
                    .build());

            Holding appleAfter = holdingRepository.findByPortfolioAndInstrument(testPortfolio, appleStock)
                    .orElseThrow();
            // AAPL: 10*150=1500, GOOGL: 1*2000=2000, total=3500
            // AAPL weight: 1500/3500*100 = 42.86
            assertThat(appleAfter.getWeight()).isEqualByComparingTo("42.86");
        }
    }

    @Test
    @DisplayName("list 응답 sub-output 에 assetClass 포함 (프론트 자산군 필터용)")
    void list_subOutput_containsAssetClass() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("150.00"))
                    .build());

            var output = holdingService.list(testPortfolio.getName());
            assertThat(output.getData()).hasSize(1);
            assertThat(output.getData().get(0).getAssetClass())
                    .as("HoldingListInquirySubOutput.assetClass 는 Instrument.assetClass 를 그대로 노출")
                    .isEqualTo(appleStock.getAssetClass());
        }
    }

    @Test
    @DisplayName("list 응답 sub-output 에 dailyChangePct/ytdReturnPct 포함 (price_history 없으면 null)")
    void list_subOutput_priceMetricsNullWhenNoHistory() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            holdingService.save(HoldingInput.builder()
                    .transactionType(TransactionType.BUY)
                    .portfolioName(testPortfolio.getName())
                    .ticker(appleStock.getTicker())
                    .quantity(new BigDecimal("10"))
                    .averagePrice(new BigDecimal("150.00"))
                    .build());

            var output = holdingService.list(testPortfolio.getName());
            assertThat(output.getData()).hasSize(1);
            // price_history seed 가 없으므로 두 필드 모두 null. "데이터 없음" 의미가 0 과 구분됨을 단언.
            assertThat(output.getData().get(0).getDailyChangePct())
                    .as("price_history 미존재 시 dailyChangePct 는 0 이 아니라 null")
                    .isNull();
            assertThat(output.getData().get(0).getYtdReturnPct())
                    .as("price_history 미존재 시 ytdReturnPct 는 0 이 아니라 null")
                    .isNull();
        }
    }
}
