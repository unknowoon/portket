package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.PortfolioSummaryOutput;
import com.portket.app.repository.*;
import com.portket.app.service.GoalService;
import com.portket.app.service.PortfolioSummaryService;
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
import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("포트폴리오 요약 통합 테스트")
class PortfolioSummaryIntegrationTest {

    @Autowired private PortfolioSummaryService portfolioSummaryService;
    @Autowired private GoalService goalService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;

    private User testUser;
    private Portfolio p1;
    private Portfolio p2;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        p1 = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        p2 = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, java.math.BigDecimal.ONE);
    }

    @Test
    @DisplayName("보유 없음 - 전부 0, Goal 없음이면 goal=null")
    void emptyState() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioSummaryOutput out = portfolioSummaryService.summarize();

            assertThat(out.getPortfolioCount()).isEqualTo(2);
            assertThat(out.getInstrumentCount()).isEqualTo(0);
            assertThat(out.getTotalValue()).isEqualByComparingTo("0");
            assertThat(out.getTotalCost()).isEqualByComparingTo("0");
            assertThat(out.getTotalGain()).isEqualByComparingTo("0");
            assertThat(out.getTotalGainPct()).isNull(); // 원가 0 → null
            assertThat(out.getAssetClassAllocation()).isEmpty();
            assertThat(out.getGoal()).isNull();
        }
    }

    @Test
    @DisplayName("포트폴리오 2개, 종목 3개, 손익 및 자산군 배분 집계")
    void summarizesHoldingsAcrossPortfolios() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("120"), AssetClass.STOCK);
        Instrument bond  = saveInstrument("KTB", new BigDecimal("110"), AssetClass.BOND);
        Instrument cash  = saveInstrument("KRW", new BigDecimal("1"), AssetClass.CASH);

        // p1: AAPL 10주 avg 100 (value 1200, cost 1000)
        holdingRepository.save(TestDataBuilder.createHolding(p1, stock, bd(10), bd(100)));
        // p2: KTB 5주 avg 105 (value 550, cost 525)
        holdingRepository.save(TestDataBuilder.createHolding(p2, bond, bd(5), bd(105)));
        // p2: CASH 300주 avg 1 (value 300, cost 300)
        holdingRepository.save(TestDataBuilder.createHolding(p2, cash, bd(300), bd(1)));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioSummaryOutput out = portfolioSummaryService.summarize();

            assertThat(out.getPortfolioCount()).isEqualTo(2);
            assertThat(out.getInstrumentCount()).isEqualTo(3);
            assertThat(out.getTotalValue()).isEqualByComparingTo("2050");  // 1200+550+300
            assertThat(out.getTotalCost()).isEqualByComparingTo("1825");   // 1000+525+300
            assertThat(out.getTotalGain()).isEqualByComparingTo("225");
            assertThat(out.getTotalGainPct()).isEqualByComparingTo("12.33"); // 225/1825*100
            assertThat(out.getAssetClassAllocation()).hasSize(3);
        }
    }

    @Test
    @DisplayName("Goal 설정 시 - goal 필드에 배분/기간 포함")
    void includesGoalWhenSet() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        holdingRepository.save(TestDataBuilder.createHolding(p1, stock, bd(10), bd(90)));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            Map<AssetClass, BigDecimal> target = new EnumMap<>(AssetClass.class);
            target.put(AssetClass.STOCK, new BigDecimal("0.60"));
            target.put(AssetClass.BOND,  new BigDecimal("0.35"));
            target.put(AssetClass.CASH,  new BigDecimal("0.05"));
            goalService.upsert(target, 60);

            PortfolioSummaryOutput out = portfolioSummaryService.summarize();

            assertThat(out.getGoal()).isNotNull();
            assertThat(out.getGoal().getHorizonMonths()).isEqualTo(60);
            assertThat(out.getGoal().getTargetAllocation().get(AssetClass.STOCK)).isEqualByComparingTo("0.60");
        }
    }

    @Test
    @DisplayName("USD 자산 환산 파이프라인 - rate=1.0 환경에서 native 값 그대로 KRW 집계")
    void usdAssetsConvertPipeline_passthrough() {
        // setUp 의 rate=1.0 사용. 환산 파이프라인이 흐르고 ZERO/null 을 반환하지 않음을 보장.
        // 진짜 환산 비율 검증은 usdAssetsConvertedToKrw_realRate1300 + FxConversionServiceTest 참조.
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        holdingRepository.save(TestDataBuilder.createHolding(p1, stock, bd(10), bd(90))); // native 1000

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioSummaryOutput out = portfolioSummaryService.summarize();

            assertThat(out.getTotalValue()).isEqualByComparingTo("1000");
            assertThat(out.getTotalCost()).isEqualByComparingTo("900");
        }
    }

    @Test
    @DisplayName("USDKRW=1300 환산 - USD 자산 1000 → 1_300_000 KRW 정확히 1300배 집계")
    void usdAssetsConvertedToKrw_realRate1300() {
        // setUp 의 rate=1.0 을 1300 으로 교체. unique constraint(currency_pair, rate_date) 충돌
        // 회피 위해 deleteAll 후 flush 로 즉시 DB 반영, 그 다음 신규 시드.
        exchangeRateRepository.deleteAll();
        exchangeRateRepository.flush();
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, new BigDecimal("1300"));

        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        holdingRepository.save(TestDataBuilder.createHolding(p1, stock, bd(10), bd(90))); // native 1000

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioSummaryOutput out = portfolioSummaryService.summarize();

            // 1000 native × 1300 rate = 1_300_000 KRW
            assertThat(out.getTotalValue()).isEqualByComparingTo("1300000");
            assertThat(out.getTotalCost()).isEqualByComparingTo("1170000");
        }
    }

    private Instrument saveInstrument(String ticker, BigDecimal price, AssetClass ac) {
        return instrumentRepository.save(
                TestDataBuilder.createInstrument(ticker, ticker, price, ac, Sector.OTHER, Region.US));
    }

    private static BigDecimal bd(int v) { return BigDecimal.valueOf(v); }
}
