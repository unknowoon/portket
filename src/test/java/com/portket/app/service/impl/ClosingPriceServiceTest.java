package com.portket.app.service.impl;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.jooq.ClosingPriceJooqQuery;
import com.portket.app.service.marketdata.ExchangeHolidayCalendar;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.DailyClose;
import com.portket.app.service.provider.PriceProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ClosingPriceServiceTest {

    private static final LocalDate DATE = LocalDate.of(2026, 10, 1);
    private final InstrumentRepository instruments = mock(InstrumentRepository.class);
    private final PriceHistoryRepository history = mock(PriceHistoryRepository.class);
    private final ClosingPriceJooqQuery closingWriter = mock(ClosingPriceJooqQuery.class);
    private final PriceProvider provider = mock(PriceProvider.class);
    private final MarketTradingDayResolver resolver = new MarketTradingDayResolver(new ExchangeHolidayCalendar());
    private PriceServiceImpl service;
    private Instrument instrument;

    @BeforeEach
    void setUp() {
        useMarketAndClock("NASDAQ", "2026-10-02T04:00:00Z");
        when(provider.isEnabled()).thenReturn(true);
        when(provider.supportsDailyClose(anyString())).thenReturn(true);
    }

    private void useMarketAndClock(String market, String now) {
        instrument = Instrument.builder().ticker(market.equals("NASDAQ") ? "AAPL" : "005930")
                .market(market).currentPrice(new BigDecimal("200")).build();
        ReflectionTestUtils.setField(instrument, "id", 1L);
        when(instruments.findAllById(List.of(1L))).thenReturn(List.of(instrument));
        service = new PriceServiceImpl(List.of(provider), instruments, history, closingWriter, resolver,
                Clock.fixed(Instant.parse(now), ZoneId.of("Asia/Seoul")));
    }

    private void givenClose(LocalDate providerDate, String amount) {
        String symbol = service.buildSymbol(instrument);
        when(provider.getDailyCloses(List.of(symbol), DATE, resolver.zoneOf(instrument.getMarket()).orElseThrow()))
                .thenReturn(Map.of(symbol, new DailyClose(providerDate, new BigDecimal(amount))));
    }

    @Test
    void rerunFetchesAndWritesTheRequestedPreviousDateWithoutUsingCurrentQuotes() {
        givenClose(DATE, "100");

        PriceUpdateResult result = service.updateClosingPrices(List.of(1L), DATE);

        assertThat(result.getSuccessCount()).isEqualTo(1);
        verify(closingWriter).upsertCloses(DATE, Map.of(1L, new BigDecimal("100")));
        // bulk SQL만 현재가를 쓴다. 관리 중인 엔티티 변경은 이후 flush에서 최신가 보호를 우회한다.
        assertThat(instrument.getCurrentPrice()).isEqualByComparingTo("200");
        verifyNoInteractions(history);
        verify(provider, never()).getPrices(anyList());
    }

    @Test
    void sameTickerFromAnotherExchangeDoesNotUpdateThisInstrument() {
        when(provider.getDailyCloses(anyList(), any(), any()))
                .thenReturn(Map.of("AAPL", new DailyClose(DATE, BigDecimal.TEN, "NYSE")));
        assertThat(service.updateClosingPrices(List.of(1L), DATE).getSuccessCount()).isZero();
        verifyNoInteractions(closingWriter);
    }

    @Test
    void databaseFailurePropagatesSoThePageAndCheckpointCanRollBack() {
        givenClose(DATE, "100");
        DataIntegrityViolationException failure = new DataIntegrityViolationException("write failed");
        doThrow(failure).when(closingWriter).upsertCloses(DATE, Map.of(1L, new BigDecimal("100")));

        assertThatThrownBy(() -> service.updateClosingPrices(List.of(1L), DATE)).isSameAs(failure);

        assertThat(instrument.getCurrentPrice()).isEqualByComparingTo("200");
        verifyNoInteractions(history);
    }

    @Test
    void providerDateMismatchCannotBeRelabeledAsTheRequestedClose() {
        givenClose(DATE.plusDays(1), "999");

        PriceUpdateResult result = service.updateClosingPrices(List.of(1L), DATE);

        assertThat(result.getFailedCount()).isEqualTo(1);
        assertThat(result.getSuccessCount()).isZero();
        assertThat(instrument.getCurrentPrice()).isEqualByComparingTo("200");
        verifyNoInteractions(history, closingWriter);
        verify(provider, never()).getPrices(anyList());
    }

    @Test
    void missingDailyBarDoesNotFallBackToTheCurrentQuote() {
        when(provider.getDailyCloses(anyList(), any(), any())).thenReturn(Map.of());

        assertThat(service.updateClosingPrices(List.of(1L), DATE).getFailedCount()).isEqualTo(1);

        verifyNoInteractions(history, closingWriter);
        verify(provider, never()).getPrices(anyList());
    }

    @ParameterizedTest
    @CsvSource({"NASDAQ,2026-10-01T19:59:00Z", "KOSPI,2026-10-01T06:29:00Z"})
    void refusesTodaysUnfinishedSessionBeforeAnyPriceRequest(String market, String now) {
        useMarketAndClock(market, now);

        assertThatThrownBy(() -> service.updateClosingPrices(List.of(1L), DATE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("마감되지 않은");

        verifyNoInteractions(history, closingWriter);
        verify(provider, never()).getDailyCloses(anyList(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({"NASDAQ,2026-10-01T21:00:00Z", "KOSPI,2026-10-01T07:00:00Z"})
    void scheduledRunAfterTheLocalCloseWritesThatTradingDay(String market, String now) {
        useMarketAndClock(market, now);
        givenClose(DATE, "123");

        assertThat(service.updateClosingPrices(List.of(1L), DATE).getSuccessCount()).isEqualTo(1);

        verify(closingWriter).upsertCloses(DATE, Map.of(1L, new BigDecimal("123")));
        assertThat(instrument.getCurrentPrice()).isEqualByComparingTo("200");
        verifyNoInteractions(history);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-09-26", "2026-01-01"})
    void weekendAndHolidayDoNotCreateAPhantomPriceRow(String date) {
        PriceUpdateResult result = service.updateClosingPrices(List.of(1L), LocalDate.parse(date));

        assertThat(result.getTotalCount()).isZero();
        assertThat(result.isSuccess()).isTrue();
        verifyNoInteractions(history, closingWriter);
        verify(provider, never()).getDailyCloses(anyList(), any(), any());
    }

    @Test
    void futureDatesAreRejectedBeforeTheProviderIsCalled() {
        assertThatThrownBy(() -> service.updateClosingPrices(List.of(1L), DATE.plusDays(2)))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(history, closingWriter);
        verify(provider, never()).getDailyCloses(anyList(), any(), any());
    }
}
