package com.portket.integration;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.constant.NavRange;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.PriceHistory;
import com.portket.app.domain.Transaction;
import com.portket.app.domain.User;
import com.portket.app.dto.NavSeriesOutput;
import com.portket.app.repository.ExchangeRateRepository;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.app.repository.UserRepository;
import com.portket.app.service.NavSeriesService;
import com.portket.util.TestDataBuilder;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("NAV 시계열 통합 테스트")
class NavSeriesIntegrationTest {

    @Autowired private NavSeriesService navSeriesService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private PriceHistoryRepository priceHistoryRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;
    @Autowired private CacheManager cacheManager;
    // 서비스가 today 를 KST Clock 으로 산출하므로 시드도 동일 Clock 으로 정렬(CI 환경존 off-by-one 방지)
    @Autowired private Clock clock;

    private User testUser;
    private Portfolio portfolio;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        portfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, BigDecimal.ONE);
        // 캐시 격리 — 테스트 간 키 충돌 방지
        if (cacheManager.getCache("navSeries") != null) {
            cacheManager.getCache("navSeries").clear();
        }
    }

    @Test
    @DisplayName("신규 가입자 — transaction/holding 없으면 NAV는 평탄선 0")
    void emptyUser() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            NavSeriesOutput out = navSeriesService.getSeries(
                    NavRange.ONE_Y, null, Benchmark.NONE, NavInterval.DAILY);

            assertThat(out.points()).isNotEmpty();
            assertThat(out.points()).allMatch(p -> p.value().compareTo(BigDecimal.ZERO) == 0);
            assertThat(out.benchmarkPoints()).isNull();
            // first NAV가 0이라 비율 계산 불가 — totalReturn=0
            assertThat(out.summary().totalReturnPct()).isEqualByComparingTo("0");
            assertThat(out.summary().alphaVsBenchmarkPct()).isNull();
        }
    }

    @Test
    @DisplayName("DEPOSIT + BUY 1건 + 가격 시계열 — 누적 수익률 검증")
    void singleHoldingTotalReturn() {
        Instrument inst = instrumentRepository.save(
                TestDataBuilder.createInstrument("AAA", "Acme", new BigDecimal("120")));

        // tx는 1Y range 시작 이전 — 첫 영업일에 누적분이 이미 반영되도록.
        LocalDate txDate = LocalDate.now(clock).minusYears(1).minusDays(10);
        transactionRepository.save(Transaction.builder()
                .user(testUser).instrument(inst)
                .transactionType(TransactionType.DEPOSIT)
                .quantity(BigDecimal.ZERO)
                .amount(new BigDecimal("1000"))
                .transactionDate(txDate).build());
        transactionRepository.save(Transaction.builder()
                .user(testUser).instrument(inst)
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .amount(new BigDecimal("1000"))
                .avgPriceAtTransaction(new BigDecimal("100"))
                .transactionDate(txDate).build());

        // NAV는 평일만 반환하므로 최종 가격은 마지막 영업일에 둔다.
        // today까지 보간하면 주말 실행에서 금요일 가격이 120보다 작아져 실패한다.
        // range=1Y의 from = today - 1Y. 그 이전 7일까지 시드해두면 forward-fill로 안전.
        LocalDate seedFrom = LocalDate.now(clock).minusYears(1).minusDays(7);
        LocalDate lastBusinessDay = LocalDate.now(clock);
        while (lastBusinessDay.getDayOfWeek() == DayOfWeek.SATURDAY
                || lastBusinessDay.getDayOfWeek() == DayOfWeek.SUNDAY) {
            lastBusinessDay = lastBusinessDay.minusDays(1);
        }
        seedPriceLine(inst, seedFrom, lastBusinessDay, new BigDecimal("100"), new BigDecimal("120"));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            NavSeriesOutput out = navSeriesService.getSeries(
                    NavRange.ONE_Y, null, Benchmark.NONE, NavInterval.DAILY);

            assertThat(out.points()).isNotEmpty();
            // 첫 영업일 close ≈ 100 (시드 시작 7일 전부터 시작) → 약간 오차 허용
            // 마지막 영업일 close = 120 → NAV = 0 cash + 10 × 120 = 1200
            BigDecimal first = out.points().get(0).value();
            BigDecimal last = out.points().get(out.points().size() - 1).value();
            assertThat(first).isCloseTo(new BigDecimal("1000"), within(new BigDecimal("30")));
            assertThat(last).isEqualByComparingTo("1200.00");
            // first ≈ 1000, last = 1200 → totalReturn 약 20%
            assertThat(out.summary().totalReturnPct().doubleValue()).isBetween(17.0, 23.0);
            assertThat(out.summary().maxDrawdownPct().signum()).isLessThanOrEqualTo(0);
        }
    }

    @Test
    @DisplayName("MONTHLY 다운샘플링 — 점이 월 수만큼만 남는다")
    void monthlyDownsample() {
        Instrument inst = instrumentRepository.save(
                TestDataBuilder.createInstrument("BBB", "Beta", new BigDecimal("100")));
        LocalDate start = LocalDate.now(clock).minusMonths(6).plusDays(1);
        transactionRepository.save(Transaction.builder()
                .user(testUser).instrument(inst)
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("1"))
                .amount(new BigDecimal("100"))
                .transactionDate(start).build());
        seedPriceLine(inst, start, LocalDate.now(clock), new BigDecimal("100"), new BigDecimal("100"));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            NavSeriesOutput out = navSeriesService.getSeries(
                    NavRange.SIX_M, null, Benchmark.NONE, NavInterval.MONTHLY);

            // 6M 범위에서 월별 1점 → 6~7개
            assertThat(out.points().size()).isBetween(6, 7);
        }
    }

    @Test
    @DisplayName("benchmark=NONE — benchmarkPoints/alpha 모두 응답에서 생략")
    void benchmarkNoneOmitted() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            NavSeriesOutput out = navSeriesService.getSeries(
                    NavRange.ONE_Y, null, Benchmark.NONE, NavInterval.DAILY);

            assertThat(out.benchmarkPoints()).isNull();
            assertThat(out.summary().alphaVsBenchmarkPct()).isNull();
        }
    }

    @Test
    @DisplayName("KOSPI instrument 미등록 — benchmarkPoints는 빈 리스트, alpha=null")
    void kospiNotRegistered() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            NavSeriesOutput out = navSeriesService.getSeries(
                    NavRange.ONE_Y, null, Benchmark.KOSPI, NavInterval.DAILY);

            // ^KS11 instrument를 시드하지 않았으므로 빈 시리즈
            assertThat(out.benchmarkPoints()).isEmpty();
            assertThat(out.summary().alphaVsBenchmarkPct()).isNull();
        }
    }

    private void seedPriceLine(Instrument inst, LocalDate from, LocalDate to,
                               BigDecimal startClose, BigDecimal endClose) {
        long totalDays = java.time.temporal.ChronoUnit.DAYS.between(from, to);
        if (totalDays <= 0) totalDays = 1;
        BigDecimal step = endClose.subtract(startClose)
                .divide(BigDecimal.valueOf(totalDays), 6, java.math.RoundingMode.HALF_UP);
        long i = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1), i++) {
            BigDecimal close = startClose.add(step.multiply(BigDecimal.valueOf(i)));
            priceHistoryRepository.save(PriceHistory.builder()
                    .instrument(inst)
                    .priceDate(d)
                    .close(close.setScale(4, java.math.RoundingMode.HALF_UP))
                    .build());
        }
    }
}
