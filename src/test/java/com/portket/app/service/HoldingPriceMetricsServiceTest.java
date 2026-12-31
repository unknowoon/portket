package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("HoldingPriceMetricsService - dailyChangePct / ytdReturnPct")
class HoldingPriceMetricsServiceTest {

    private PriceHistoryRepository repo;
    private MarketTradingDayResolver resolver;
    private HoldingPriceMetricsService service;

    private static final LocalDate TODAY = LocalDate.of(2026, 4, 15);

    @BeforeEach
    void setUp() {
        repo = mock(PriceHistoryRepository.class);
        resolver = mock(MarketTradingDayResolver.class);
        Clock fixed = Clock.fixed(
                TODAY.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant(),
                ZoneId.of("Asia/Seoul"));
        // 기본 스텁: 시장 인지 today 를 TODAY 로 고정 — 기존 검증 의도(전일/YTD 앵커)를 유지.
        // 뉴욕/서울 존 rebase 결정성은 MarketTradingDayResolverTest 가 별도로 잠근다.
        when(resolver.todayIn(any(), any())).thenReturn(TODAY);
        service = new HoldingPriceMetricsService(repo, fixed, resolver);
    }

    @Test
    @DisplayName("dailyChangePct - 전일 종가 100, 현재가 110 이면 +10%")
    void daily_positive() {
        Instrument inst = instrument(1L, new BigDecimal("110"));
        when(repo.findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(eq(1L), eq(TODAY)))
                .thenReturn(Optional.of(history(new BigDecimal("100"))));

        assertThat(service.calcDailyChangePct(inst)).isEqualByComparingTo("10.0000");
    }

    @Test
    @DisplayName("dailyChangePct - 전일 종가 데이터 없으면 null (0 과 구분)")
    void daily_noPrev_returnsNull() {
        Instrument inst = instrument(1L, new BigDecimal("110"));
        when(repo.findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(eq(1L), any()))
                .thenReturn(Optional.empty());

        assertThat(service.calcDailyChangePct(inst)).isNull();
    }

    @Test
    @DisplayName("dailyChangePct - 현재가 null 이면 null")
    void daily_noCurrentPrice_returnsNull() {
        Instrument inst = instrument(1L, null);
        assertThat(service.calcDailyChangePct(inst)).isNull();
    }

    @Test
    @DisplayName("ytdReturnPct - 연초 첫 영업일 종가 200, 현재가 250 이면 +25%")
    void ytd_positive() {
        Instrument inst = instrument(1L, new BigDecimal("250"));
        when(repo.findFirstByInstrumentIdAndPriceDateGreaterThanEqualOrderByPriceDateAsc(
                eq(1L), eq(LocalDate.of(2026, 1, 1))))
                .thenReturn(Optional.of(history(new BigDecimal("200"))));

        assertThat(service.calcYtdReturnPct(inst)).isEqualByComparingTo("25.0000");
    }

    @Test
    @DisplayName("ytdReturnPct - YTD 시작 데이터 없으면 null (계산 불가)")
    void ytd_noStart_returnsNull() {
        Instrument inst = instrument(1L, new BigDecimal("250"));
        when(repo.findFirstByInstrumentIdAndPriceDateGreaterThanEqualOrderByPriceDateAsc(
                eq(1L), any()))
                .thenReturn(Optional.empty());

        assertThat(service.calcYtdReturnPct(inst)).isNull();
    }

    @Test
    @DisplayName("ytdReturnPct - 시작가가 0 이면 division by zero 회피하여 null")
    void ytd_zeroBase_returnsNull() {
        Instrument inst = instrument(1L, new BigDecimal("250"));
        when(repo.findFirstByInstrumentIdAndPriceDateGreaterThanEqualOrderByPriceDateAsc(
                eq(1L), any()))
                .thenReturn(Optional.of(history(BigDecimal.ZERO)));

        assertThat(service.calcYtdReturnPct(inst)).isNull();
    }

    @Test
    @DisplayName("dailyChangePct - today 앵커를 시장(뉴욕) 거래일 축으로 조회한다")
    void daily_usesMarketAwareToday() {
        // KST 자정이 뉴욕에선 전일 — 시장 인지 today 는 뉴욕 date 로 잡혀야 한다
        LocalDate nyToday = LocalDate.of(2026, 4, 14);
        when(resolver.todayIn(eq("NASDAQ"), any())).thenReturn(nyToday);
        Instrument inst = instrument(1L, new BigDecimal("110"));
        when(repo.findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(eq(1L), eq(nyToday)))
                .thenReturn(Optional.of(history(new BigDecimal("100"))));

        assertThat(service.calcDailyChangePct(inst)).isEqualByComparingTo("10.0000");
        verify(resolver).todayIn(eq("NASDAQ"), any());
    }

    @Test
    @DisplayName("프리마켓 창 잔여 - 세션 미개시 시 현재가=직전 종가라 dailyChange≈0 (장중 한정 개선의 잔여)")
    void daily_premarketWindow_residualNearZero() {
        // 뉴욕 date 가 새 거래일로 넘어갔으나 세션 미개시 → 당일 행이 직전 종가로 조기 스탬프,
        // 현재가도 아직 직전 종가와 동일 → dailyChange 가 0 으로 남는다(null 아님, 데이터는 존재).
        Instrument inst = instrument(1L, new BigDecimal("100"));
        when(repo.findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(eq(1L), eq(TODAY)))
                .thenReturn(Optional.of(history(new BigDecimal("100"))));

        assertThat(service.calcDailyChangePct(inst)).isEqualByComparingTo("0.0000");
    }

    @Test
    @DisplayName("세션 후 자가치유 - 현재가가 갱신되면 dailyChange 가 실제 변동으로 잡힌다")
    void daily_afterSession_selfHeals() {
        Instrument inst = instrument(1L, new BigDecimal("110"));
        when(repo.findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(eq(1L), eq(TODAY)))
                .thenReturn(Optional.of(history(new BigDecimal("100"))));

        assertThat(service.calcDailyChangePct(inst)).isEqualByComparingTo("10.0000");
    }

    private Instrument instrument(Long id, BigDecimal current) {
        return Instrument.builder()
                .id(id)
                .ticker("X")
                .name("X")
                .currentPrice(current)
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .assetClass(AssetClass.STOCK)
                .build();
    }

    private PriceHistory history(BigDecimal close) {
        return PriceHistory.builder()
                .priceDate(TODAY.minusDays(1))
                .close(close)
                .build();
    }
}
