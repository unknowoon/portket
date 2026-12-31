package com.portket.app.service.impl;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.Region;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.jooq.ClosingPriceJooqQuery;
import com.portket.app.service.PriceService;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.DailyClose;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("PriceServiceImpl#buildSymbol 시장 분기 테스트")
class PriceServiceImplTest {

    private PriceServiceImpl service;
    private PriceHistoryRepository priceHistoryRepository;

    @BeforeEach
    void setUp() {
        priceHistoryRepository = mock(PriceHistoryRepository.class);
        service = new PriceServiceImpl(
                List.of(),
                mock(InstrumentRepository.class),
                priceHistoryRepository,
                mock(ClosingPriceJooqQuery.class),
                mock(MarketTradingDayResolver.class),
                Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), ZoneId.of("Asia/Seoul"))
        );
    }

    @Test
    @DisplayName("NASDAQ 시장의 단축코드는 접미사 없이 그대로 반환된다 (예: AAPL)")
    void nasdaq_그대로_통과() {
        Instrument inst = us("AAPL", "NASDAQ");
        assertThat(service.buildSymbol(inst)).isEqualTo("AAPL");
    }

    @Test
    @DisplayName("NYSE 시장의 단축코드도 그대로 통과 (예: BRK.B)")
    void nyse_그대로_통과() {
        Instrument inst = us("BRK.B", "NYSE");
        assertThat(service.buildSymbol(inst)).isEqualTo("BRK.B");
    }

    @Test
    @DisplayName("AMEX 시장의 단축코드도 그대로 통과")
    void amex_그대로_통과() {
        Instrument inst = us("SPY", "AMEX");
        assertThat(service.buildSymbol(inst)).isEqualTo("SPY");
    }

    @Test
    @DisplayName("KOSPI 회귀 가드 — .KS 접미사 부착이 유지된다")
    void kospi_회귀가드() {
        Instrument inst = kr("005930", "KOSPI");
        assertThat(service.buildSymbol(inst)).isEqualTo("005930.KS");
    }

    @Test
    @DisplayName("KOSDAQ 회귀 가드 — .KQ 접미사 부착이 유지된다")
    void kosdaq_회귀가드() {
        Instrument inst = kr("035420", "KOSDAQ");
        assertThat(service.buildSymbol(inst)).isEqualTo("035420.KQ");
    }

    @Test
    @DisplayName("시장 표기 대소문자가 섞여 들어와도 미국 분기는 잡힌다")
    void 시장_표기_대소문자_허용() {
        Instrument inst = us("AAPL", "nasdaq");
        assertThat(service.buildSymbol(inst)).isEqualTo("AAPL");
    }

    @Test
    @DisplayName("KOSDAQ GLOBAL 은 코스닥 소속이라 .KQ 가 붙는다")
    void 코스닥글로벌은_KQ() {
        Instrument inst = kr("003380", "KOSDAQ GLOBAL");
        assertThat(service.buildSymbol(inst)).isEqualTo("003380.KQ");
    }

    @Test
    @DisplayName("KONEX 는 접미사를 붙이지 않는다 — 야후가 다른 종목 값을 준다")
    void 코넥스는_접미사_없음() {
        Instrument inst = kr("052960", "KONEX");
        assertThat(service.buildSymbol(inst)).isEqualTo("052960");
    }

    // ===================== writeHistoricalCloses (백필 적재) =====================

    @Test
    @DisplayName("결측 날짜만 upsert 되고 이미 존재하는 날은 덮지 않는다")
    void writeHistoricalCloses_결측만_적재_기존_보존() {
        // given
        Instrument inst = mock(Instrument.class);
        when(inst.getId()).thenReturn(1L);
        LocalDate todayNy = LocalDate.of(2025, 6, 10);
        LocalDate windowStart = todayNy.minusYears(1);
        LocalDate d1 = LocalDate.of(2025, 6, 2);
        LocalDate d2 = LocalDate.of(2025, 6, 3); // 이미 보유
        LocalDate d3 = LocalDate.of(2025, 6, 4);

        when(priceHistoryRepository.findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                eq(1L), any(), any()))
                .thenReturn(List.of(PriceHistory.builder().priceDate(d2).close(new BigDecimal("101")).build()));

        List<DailyClose> series = List.of(
                new DailyClose(d1, new BigDecimal("100")),
                new DailyClose(d2, new BigDecimal("999")), // 보유일 — 덮지 않아야
                new DailyClose(d3, new BigDecimal("102")));

        // when
        PriceService.InstrumentWriteOutcome outcome =
                service.writeHistoricalCloses(inst, series, windowStart, todayNy);

        // then
        assertThat(outcome.insertedDays()).isEqualTo(2);
        assertThat(outcome.existingDays()).isEqualTo(1);
        assertThat(outcome.todaySkipped()).isZero();
        assertThat(outcome.firstDate()).isEqualTo(d1);
        assertThat(outcome.lastDate()).isEqualTo(d3);
        // 결측 2일만 save(=upsert). 보유일 d2 는 point-lookup 조차 하지 않는다.
        verify(priceHistoryRepository, times(2)).save(any(PriceHistory.class));
        verify(priceHistoryRepository, never()).findByInstrumentIdAndPriceDate(anyLong(), eq(d2));
    }

    @Test
    @DisplayName("NY-오늘 이후 봉은 backfill 이 건드리지 않는다(todaySkipped)")
    void writeHistoricalCloses_오늘이후_스킵() {
        // given
        Instrument inst = mock(Instrument.class);
        when(inst.getId()).thenReturn(1L);
        LocalDate todayNy = LocalDate.of(2025, 6, 4);
        LocalDate windowStart = todayNy.minusYears(1);
        lenient().when(priceHistoryRepository.findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                eq(1L), any(), any())).thenReturn(List.of());

        List<DailyClose> series = List.of(
                new DailyClose(LocalDate.of(2025, 6, 3), new BigDecimal("100")), // 과거 → insert
                new DailyClose(LocalDate.of(2025, 6, 4), new BigDecimal("101")), // == today → skip
                new DailyClose(LocalDate.of(2025, 6, 5), new BigDecimal("102"))); // 미래 → skip

        // when
        PriceService.InstrumentWriteOutcome outcome =
                service.writeHistoricalCloses(inst, series, windowStart, todayNy);

        // then
        assertThat(outcome.insertedDays()).isEqualTo(1);
        assertThat(outcome.todaySkipped()).isEqualTo(2);
        verify(priceHistoryRepository, times(1)).save(any(PriceHistory.class));
    }

    @Test
    @DisplayName("동일 뉴욕 날짜가 둘 이상이면 last-wins 로 dedup 되어 upsert 는 1회만 일어난다")
    void writeHistoricalCloses_동일날짜_dedup_lastWins() {
        // given
        Instrument inst = mock(Instrument.class);
        when(inst.getId()).thenReturn(1L);
        LocalDate todayNy = LocalDate.of(2025, 6, 10);
        LocalDate windowStart = todayNy.minusYears(1);
        LocalDate d = LocalDate.of(2025, 6, 2);
        when(priceHistoryRepository.findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                eq(1L), any(), any())).thenReturn(List.of());

        List<DailyClose> series = List.of(
                new DailyClose(d, new BigDecimal("100")),
                new DailyClose(d, new BigDecimal("105"))); // 같은 날 재등장 → 105 가 이긴다

        // when
        PriceService.InstrumentWriteOutcome outcome =
                service.writeHistoricalCloses(inst, series, windowStart, todayNy);

        // then — 같은 날짜 2회 upsert(UNIQUE 위반) 없이 1회, 마지막 값으로.
        assertThat(outcome.insertedDays()).isEqualTo(1);
        ArgumentCaptor<PriceHistory> saved = ArgumentCaptor.forClass(PriceHistory.class);
        verify(priceHistoryRepository, times(1)).save(saved.capture());
        assertThat(saved.getValue().getPriceDate()).isEqualTo(d);
        assertThat(saved.getValue().getClose()).isEqualByComparingTo("105");
    }

    @Test
    @DisplayName("멱등: 모든 날짜가 이미 보유일이면 upsert 가 아예 호출되지 않는다(no-op)")
    void writeHistoricalCloses_전부보유_noop() {
        // given
        Instrument inst = mock(Instrument.class);
        when(inst.getId()).thenReturn(1L);
        LocalDate todayNy = LocalDate.of(2025, 6, 10);
        LocalDate windowStart = todayNy.minusYears(1);
        LocalDate d1 = LocalDate.of(2025, 6, 2);
        LocalDate d2 = LocalDate.of(2025, 6, 3);
        when(priceHistoryRepository.findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                eq(1L), any(), any()))
                .thenReturn(List.of(
                        PriceHistory.builder().priceDate(d1).close(new BigDecimal("100")).build(),
                        PriceHistory.builder().priceDate(d2).close(new BigDecimal("101")).build()));

        List<DailyClose> series = List.of(
                new DailyClose(d1, new BigDecimal("100")),
                new DailyClose(d2, new BigDecimal("101")));

        // when
        PriceService.InstrumentWriteOutcome outcome =
                service.writeHistoricalCloses(inst, series, windowStart, todayNy);

        // then
        assertThat(outcome.insertedDays()).isZero();
        assertThat(outcome.existingDays()).isEqualTo(2);
        assertThat(outcome.firstDate()).isNull();
        verify(priceHistoryRepository, never()).save(any(PriceHistory.class));
    }

    private static Instrument us(String ticker, String market) {
        return Instrument.builder()
                .name("Test " + ticker)
                .ticker(ticker)
                .country("US")
                .market(market)
                .currency(Currency.USD)
                .assetClass(AssetClass.STOCK)
                .region(Region.US)
                .build();
    }

    private static Instrument kr(String ticker, String market) {
        return Instrument.builder()
                .name("테스트 " + ticker)
                .ticker(ticker)
                .country("KR")
                .market(market)
                .currency(Currency.KRW)
                .assetClass(AssetClass.STOCK)
                .region(Region.KR)
                .build();
    }
}
