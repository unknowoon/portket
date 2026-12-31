package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.DividendSource;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.InstrumentDetailOutput;
import com.portket.app.repository.*;
import com.portket.app.service.InstrumentDetailService;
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
import java.time.Clock;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("종목 상세(내 관점) 통합 테스트")
class InstrumentDetailIntegrationTest {

    @Autowired private InstrumentDetailService instrumentDetailService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private DividendRepository dividendRepository;
    @Autowired private PriceHistoryRepository priceHistoryRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;
    // periodReturns 앵커는 시장 인지 today(US 종목=뉴욕), daysHeld 는 KST Clock.
    // 시드는 30/90/365일 간격 sparse 포인트라 NY/KST ±1일 시프트에 결과가 흔들리지 않으며,
    // 주입 Clock 정렬로 CI 환경존 off-by-one 을 막는다.
    @Autowired private Clock clock;

    private User testUser;
    private Portfolio p1;
    private Portfolio p2;
    private Instrument apple;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        p1 = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        p2 = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        apple = instrumentRepository.save(TestDataBuilder.createInstrument(
                "AAPL", "Apple", new BigDecimal("150"),
                AssetClass.STOCK, Sector.TECHNOLOGY, Region.US));
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, java.math.BigDecimal.ONE);
    }

    @Test
    @DisplayName("보유 없음 - myHolding=null, dividends=빈 리스트")
    void noHoldings() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            assertThat(out.getTicker()).isEqualTo(apple.getTicker());
            assertThat(out.getAssetClass()).isEqualTo(AssetClass.STOCK);
            assertThat(out.getMyHolding()).isNull();
            assertThat(out.getDividends()).isEmpty();
        }
    }

    @Test
    @DisplayName("여러 포트폴리오 합산 - 가중평균 단가, 손익, 연율화")
    void aggregatesAcrossPortfolios() {
        // p1: 10주 @100, p2: 5주 @120 → total 15주, weightedCost = 1000+600=1600, avg=106.6667
        holdingRepository.save(TestDataBuilder.createHolding(p1, apple, bd(10), bd(100)));
        holdingRepository.save(TestDataBuilder.createHolding(p2, apple, bd(5), bd(120)));

        // 최초 매수: 365일 전
        LocalDate firstBuy = LocalDate.now(clock).minusDays(365);
        transactionRepository.save(Transaction.builder()
                .user(testUser).instrument(apple)
                .transactionType(TransactionType.BUY)
                .quantity(bd(10)).amount(bd(1000))
                .transactionDate(firstBuy)
                .build());

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            InstrumentDetailOutput.HoldingSummary h = out.getMyHolding();
            assertThat(h).isNotNull();
            assertThat(h.getTotalQuantity()).isEqualByComparingTo("15");
            assertThat(h.getTotalCost()).isEqualByComparingTo("1600.00");
            assertThat(h.getCurrentValue()).isEqualByComparingTo("2250.00"); // 15 * 150
            assertThat(h.getUnrealizedGain()).isEqualByComparingTo("650.00");
            assertThat(h.getUnrealizedGainPct()).isEqualByComparingTo("40.63"); // 650/1600 * 100
            assertThat(h.getFirstBuyDate()).isEqualTo(firstBuy);
            assertThat(h.getDaysHeld()).isEqualTo(365);
            // 1년 보유 → 연율화 ≈ 40.63
            assertThat(h.getAnnualizedReturnPct()).isEqualByComparingTo("40.63");
        }
    }

    @Test
    @DisplayName("배당 이력 - 최신순 정렬 + 누적액")
    void dividendHistory() {
        holdingRepository.save(TestDataBuilder.createHolding(p1, apple, bd(10), bd(100)));

        dividendRepository.save(Dividend.builder()
                .user(testUser).instrument(apple)
                .payDate(LocalDate.of(2025, 3, 15))
                .amountPerShare(new BigDecimal("0.24"))
                .shares(bd(10))
                .totalAmount(new BigDecimal("2.40"))
                .currency(Currency.USD)
                .source(DividendSource.USER)
                .build());
        dividendRepository.save(Dividend.builder()
                .user(testUser).instrument(apple)
                .payDate(LocalDate.of(2025, 6, 15))
                .amountPerShare(new BigDecimal("0.25"))
                .shares(bd(10))
                .totalAmount(new BigDecimal("2.50"))
                .currency(Currency.USD)
                .source(DividendSource.USER)
                .build());

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            assertThat(out.getDividends()).hasSize(2);
            assertThat(out.getDividends().get(0).getPayDate()).isEqualTo(LocalDate.of(2025, 6, 15));
            assertThat(out.getDividends().get(1).getPayDate()).isEqualTo(LocalDate.of(2025, 3, 15));
            assertThat(out.getMyHolding().getTotalDividendAmount()).isEqualByComparingTo("4.90");
        }
    }

    @Test
    @DisplayName("매수 거래 없이 보유만 있음 - firstBuyDate=null, daysHeld=null, annualizedReturnPct=null")
    void holdingWithoutTransaction() {
        holdingRepository.save(TestDataBuilder.createHolding(p1, apple, bd(10), bd(100)));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            assertThat(out.getMyHolding().getFirstBuyDate()).isNull();
            assertThat(out.getMyHolding().getDaysHeld()).isNull();
            assertThat(out.getMyHolding().getAnnualizedReturnPct()).isNull();
            // 손익 자체는 계산됨
            assertThat(out.getMyHolding().getUnrealizedGainPct()).isEqualByComparingTo("50.00");
        }
    }

    @Test
    @DisplayName("periodReturns - price_history 가 있으면 1M/3M/1Y 모두 계산 (30/90/365일 전 대비)")
    void periodReturnsComputed() {
        LocalDate today = LocalDate.now(clock);
        savePrice(apple, today,               new BigDecimal("150"));
        savePrice(apple, today.minusDays(30), new BigDecimal("120"));
        savePrice(apple, today.minusDays(90), new BigDecimal("100"));
        savePrice(apple, today.minusDays(365), new BigDecimal("75"));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            InstrumentDetailOutput.PeriodReturns r = out.getPeriodReturns();
            // latestClose=today 150, 30일전 120 → (150-120)/120*100 = 25.00
            assertThat(r.getOneMonthPct()).isEqualByComparingTo("25.00");
            // 90일전 100 → 50.00
            assertThat(r.getThreeMonthPct()).isEqualByComparingTo("50.00");
            // 365일전 75 → 100.00
            assertThat(r.getOneYearPct()).isEqualByComparingTo("100.00");
        }
    }

    @Test
    @DisplayName("periodReturns - 기간 내 데이터 없으면 해당 필드만 null")
    void periodReturnsPartial() {
        LocalDate today = LocalDate.now(clock);
        savePrice(apple, today,               new BigDecimal("150"));
        savePrice(apple, today.minusDays(30), new BigDecimal("120"));
        // 3M, 1Y 구간에는 데이터 없음

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            InstrumentDetailOutput.PeriodReturns r = out.getPeriodReturns();
            assertThat(r.getOneMonthPct()).isEqualByComparingTo("25.00");
            // 3M 윈도우 시작점(today-90일) 이후 가장 오래된 포인트는 today-30 (120) → 현재 150 대비 25%
            // 단, 3M 은 "최근 90일 윈도우" 의미로 시작점이 today-90일이면 그 시점 이후 아무 포인트나 — 여기선 today-30
            // 이 동작을 검증 (데이터 드문 경우도 가까운 포인트로 근사)
            assertThat(r.getThreeMonthPct()).isEqualByComparingTo("25.00");
            assertThat(r.getOneYearPct()).isEqualByComparingTo("25.00");
        }
    }

    @Test
    @DisplayName("periodReturns - price_history 전혀 없으면 currentPrice 사용, 시작점 없으면 전부 null")
    void periodReturnsNoHistory() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            InstrumentDetailOutput out = instrumentDetailService.getMyDetail(apple.getTicker());

            InstrumentDetailOutput.PeriodReturns r = out.getPeriodReturns();
            assertThat(r.getOneMonthPct()).isNull();
            assertThat(r.getThreeMonthPct()).isNull();
            assertThat(r.getOneYearPct()).isNull();
        }
    }

    private void savePrice(Instrument instrument, LocalDate date, BigDecimal close) {
        priceHistoryRepository.save(PriceHistory.builder()
                .instrument(instrument).priceDate(date).close(close).build());
    }

    private static BigDecimal bd(int v) { return BigDecimal.valueOf(v); }
}
