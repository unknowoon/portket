package com.portket.integration;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.dto.PriceBackfillResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.service.PriceBackfillService;
import com.portket.app.service.provider.DailyClose;
import com.portket.app.service.provider.DailyHistory;
import com.portket.app.service.provider.YahooFinancePriceProvider;
import com.portket.util.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("미국 과거 종가 백필 통합 테스트")
class PriceBackfillIntegrationTest {

    private static final ZoneId NY = ZoneId.of("America/New_York");

    @Autowired private PriceBackfillService backfillService;
    @Autowired private PriceHistoryRepository priceHistoryRepository;
    @Autowired private InstrumentRepository instrumentRepository;

    // Yahoo I/O 는 stub — 실 DB 적재/멱등/보존만 검증.
    @MockBean private YahooFinancePriceProvider yahooProvider;

    private Instrument apple;
    private LocalDate todayNy;

    @BeforeEach
    void setUp() {
        apple = instrumentRepository.save(TestDataBuilder.createInstrument(
                "AAPL", "Apple", new BigDecimal("150"))); // market=NASDAQ
        todayNy = LocalDate.now(NY);
    }

    private void stubHistory(List<DailyClose> closes, int nullSkipped) {
        DailyHistory h = new DailyHistory(closes, closes.size() + nullSkipped, nullSkipped, "1y");
        when(yahooProvider.getDailyHistory(any(), eq("1y"))).thenReturn(h);
    }

    private int rowsInWindow() {
        return priceHistoryRepository.findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                apple.getId(), todayNy.minusYears(2), todayNy.plusDays(5)).size();
    }

    private void seed(LocalDate date, String close) {
        priceHistoryRepository.save(PriceHistory.builder()
                .instrument(apple)
                .priceDate(date)
                .close(new BigDecimal(close))
                .build());
    }

    @Test
    @DisplayName("이력 없는 미국 종목 백필 시 결측 날짜가 적재되고, 재백필해도 행수가 변하지 않는다(멱등)")
    void 골든_그리고_멱등() {
        stubHistory(List.of(
                new DailyClose(todayNy.minusDays(5), new BigDecimal("100")),
                new DailyClose(todayNy.minusDays(4), new BigDecimal("101")),
                new DailyClose(todayNy.minusDays(3), new BigDecimal("102"))), 0);

        // 1차 백필
        PriceBackfillResult first = backfillService.backfillUsHistory(List.of(apple.getId()));
        assertThat(first.getSucceededInstruments()).isEqualTo(1);
        assertThat(first.getTotalDaysInserted()).isEqualTo(3);
        int afterFirst = rowsInWindow();
        assertThat(afterFirst).isEqualTo(3);

        // 2차 백필 — 모든 날짜가 보유일 → insert 0, 행수 불변
        PriceBackfillResult second = backfillService.backfillUsHistory(List.of(apple.getId()));
        assertThat(second.getTotalDaysInserted()).isZero();
        assertThat(second.getCoverage()).singleElement()
                .satisfies(c -> assertThat(c.insertedDays()).isZero());
        assertThat(rowsInWindow()).isEqualTo(afterFirst);
    }

    @Test
    @DisplayName("산재 결측만 채우고 기존 보유일은 덮지 않으며 NY-오늘 봉은 건드리지 않는다")
    void 산재_gapfill_기존보존_today스킵() {
        LocalDate exist1 = todayNy.minusDays(5);
        LocalDate exist2 = todayNy.minusDays(4);
        LocalDate missing = todayNy.minusDays(3);
        seed(exist1, "50");
        seed(exist2, "51");

        stubHistory(List.of(
                new DailyClose(exist1, new BigDecimal("999")), // 보유 → 덮지 않음
                new DailyClose(exist2, new BigDecimal("999")), // 보유 → 덮지 않음
                new DailyClose(missing, new BigDecimal("52")),  // 결측 → insert
                new DailyClose(todayNy, new BigDecimal("60"))),  // == NY-오늘 → skip
                0);

        PriceBackfillResult r = backfillService.backfillUsHistory(List.of(apple.getId()));

        assertThat(r.getCoverage()).singleElement().satisfies(c -> {
            assertThat(c.insertedDays()).isEqualTo(1);
            assertThat(c.existingDays()).isEqualTo(2);
            assertThat(c.todaySkipped()).isEqualTo(1);
        });
        // 결측 1일만 새로 적재 (2 보유 + 1 신규 = 3), NY-오늘 봉은 미적재.
        assertThat(rowsInWindow()).isEqualTo(3);
        assertThat(priceHistoryRepository.findByInstrumentIdAndPriceDate(apple.getId(), todayNy)).isEmpty();
        // 기존 값 보존 — 999 로 덮이지 않았다.
        assertThat(priceHistoryRepository.findByInstrumentIdAndPriceDate(apple.getId(), exist1))
                .get().extracting(PriceHistory::getClose)
                .satisfies(v -> assertThat((BigDecimal) v).isEqualByComparingTo("50"));
    }
}
