package com.portket.app.service.impl;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceBackfillResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.service.PriceService;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.DailyClose;
import com.portket.app.service.provider.DailyHistory;
import com.portket.app.service.provider.YahooFinancePriceProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("PriceBackfillServiceImpl (백필 orchestrator) 테스트")
class PriceBackfillServiceImplTest {

    private static final LocalDate TODAY_NY = LocalDate.of(2025, 6, 10);
    private static final LocalDate D1 = LocalDate.of(2025, 6, 2);

    @Mock private PriceService priceService;
    @Mock private YahooFinancePriceProvider yahooProvider;
    @Mock private InstrumentRepository instrumentRepository;
    @Mock private PriceHistoryRepository priceHistoryRepository;
    @Mock private MarketTradingDayResolver resolver;

    private final Clock clock = Clock.fixed(Instant.parse("2025-06-10T12:00:00Z"), ZoneId.of("Asia/Seoul"));

    private PriceBackfillServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new PriceBackfillServiceImpl(
                priceService, yahooProvider, instrumentRepository, priceHistoryRepository, resolver, clock);
    }

    private Instrument inst(Long id, String ticker, String market) {
        Instrument i = mock(Instrument.class);
        lenient().when(i.getId()).thenReturn(id);
        lenient().when(i.getTicker()).thenReturn(ticker);
        lenient().when(i.getMarket()).thenReturn(market);
        return i;
    }

    private DailyHistory history(int rawPoints, int nullSkipped) {
        return new DailyHistory(List.of(new DailyClose(D1, new BigDecimal("100"))), rawPoints, nullSkipped, "1y");
    }

    private PriceService.InstrumentWriteOutcome outcome(int inserted, int existing, int todaySkip) {
        return new PriceService.InstrumentWriteOutcome(inserted, existing, todaySkip, D1, TODAY_NY.minusDays(1));
    }

    @Test
    @DisplayName("이력 없는 미국 종목 백필 시 결측이 적재되고 succeeded 로 집계된다")
    void 이력없는_US_백필() throws Exception {
        Instrument aapl = inst(1L, "AAPL", "NASDAQ");
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(instrumentRepository.findUsInstrumentsByCoverageAsc(any(), any(), any()))
                .thenReturn(List.of(aapl));
        when(yahooProvider.getDailyHistory("AAPL", "1y")).thenReturn(history(5, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(5, 0, 0));

        PriceBackfillResult r = service.backfillUsHistory(false, 10);

        assertThat(r.getTotalInstruments()).isEqualTo(1);
        assertThat(r.getSucceededInstruments()).isEqualTo(1);
        assertThat(r.getFailedInstruments()).isZero();
        assertThat(r.getTotalDaysInserted()).isEqualTo(5);
        assertThat(r.isFullScan()).isFalse();
        assertThat(r.getRange()).isEqualTo("1y");
        assertThat(r.isSuccess()).isTrue();
        assertThat(r.getCoverage()).singleElement()
                .satisfies(c -> {
                    assertThat(c.insertedDays()).isEqualTo(5);
                    assertThat(c.fetchFailed()).isFalse();
                    assertThat(c.symbol()).isEqualTo("AAPL");
                });
    }

    @Test
    @DisplayName("fullScan=true 면 전 US 종목을 조회하고 커버리지 정렬 쿼리는 쓰지 않는다")
    void fullScan_스코프() {
        Instrument aapl = inst(1L, "AAPL", "NASDAQ");
        Instrument msft = inst(2L, "MSFT", "NASDAQ");
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(instrumentRepository.findAllUsInstruments()).thenReturn(List.of(aapl, msft));
        when(yahooProvider.getDailyHistory(anyString(), eq("1y"))).thenReturn(history(200, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(0, 200, 0));

        PriceBackfillResult r = service.backfillUsHistory(true, 999);

        assertThat(r.isFullScan()).isTrue();
        assertThat(r.getTotalInstruments()).isEqualTo(2);
        verify(instrumentRepository, times(1)).findAllUsInstruments();
        verify(instrumentRepository, never()).findUsInstrumentsByCoverageAsc(any(), any(), any());
    }

    @Test
    @DisplayName("fullScan 에서 창 커버리지가 기대 거래일 수 이상인 종목은 Yahoo 미호출로 건너뛴다(skippedComplete)")
    void fullScan_완비종목_스킵() {
        Instrument full = inst(1L, "FULL", "NASDAQ");
        Instrument gap = inst(2L, "GAP", "NASDAQ");
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(resolver.exactTradingDayCount(anyString(), any(), any())).thenReturn(OptionalInt.of(250));
        when(instrumentRepository.findAllUsInstruments()).thenReturn(List.of(full, gap));
        when(priceHistoryRepository.countByInstrumentIdAndPriceDateGreaterThanEqualAndPriceDateLessThan(
                eq(1L), any(), any())).thenReturn(250L);
        when(priceHistoryRepository.countByInstrumentIdAndPriceDateGreaterThanEqualAndPriceDateLessThan(
                eq(2L), any(), any())).thenReturn(100L);
        when(yahooProvider.getDailyHistory("GAP", "1y")).thenReturn(history(250, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(150, 100, 0));

        PriceBackfillResult r = service.backfillUsHistory(true, 0);

        assertThat(r.getSkippedComplete()).isEqualTo(1);
        assertThat(r.getSucceededInstruments()).isEqualTo(1);
        assertThat(r.getFailedInstruments()).isZero();
        assertThat(r.isSuccess()).isTrue();
        assertThat(r.getCoverage()).anySatisfy(c -> {
            assertThat(c.symbol()).isEqualTo("FULL");
            assertThat(c.existingDays()).isEqualTo(250);
            assertThat(c.error()).contains("완비");
        });
        // 완비 종목은 Yahoo 도 DB 쓰기도 호출되지 않는다.
        verify(yahooProvider, never()).getDailyHistory(eq("FULL"), anyString());
        verify(priceService, never()).writeHistoricalCloses(eq(full), any(), any(), any());
    }

    @Test
    @DisplayName("fullScan 이라도 기대 거래일 수를 알 수 없으면(캘린더 미보유 연도) 스킵 없이 전량 재수집한다")
    void fullScan_기대치불명_스킵없음() {
        Instrument aapl = inst(1L, "AAPL", "NASDAQ");
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(resolver.exactTradingDayCount(anyString(), any(), any())).thenReturn(OptionalInt.empty());
        when(instrumentRepository.findAllUsInstruments()).thenReturn(List.of(aapl));
        when(yahooProvider.getDailyHistory("AAPL", "1y")).thenReturn(history(250, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(0, 250, 0));

        PriceBackfillResult r = service.backfillUsHistory(true, 0);

        assertThat(r.getSkippedComplete()).isZero();
        assertThat(r.getSucceededInstruments()).isEqualTo(1);
        verify(priceHistoryRepository, never())
                .countByInstrumentIdAndPriceDateGreaterThanEqualAndPriceDateLessThan(any(), any(), any());
    }

    @Test
    @DisplayName("이미 완비된 종목은 조회하되 insertedDays=0 no-op 이어도 succeeded 로 집계된다")
    void 완비_noop_succeeded() {
        Instrument aapl = inst(1L, "AAPL", "NASDAQ");
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(instrumentRepository.findUsInstrumentsByCoverageAsc(any(), any(), any()))
                .thenReturn(List.of(aapl));
        when(yahooProvider.getDailyHistory("AAPL", "1y")).thenReturn(history(250, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(0, 250, 0));

        PriceBackfillResult r = service.backfillUsHistory(false, 50);

        assertThat(r.getSucceededInstruments()).isEqualTo(1);
        assertThat(r.getFailedInstruments()).isZero();
        assertThat(r.getTotalDaysInserted()).isZero();
    }

    @Test
    @DisplayName("상장 1년 미만이라 야후가 30 거래일만 줘도 결측이 채워지면 succeeded 로 집계된다(오탐 없음)")
    void 어린종목_succeeded() {
        Instrument young = inst(1L, "NEW", "NASDAQ");
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(instrumentRepository.findUsInstrumentsByCoverageAsc(any(), any(), any()))
                .thenReturn(List.of(young));
        when(yahooProvider.getDailyHistory("NEW", "1y")).thenReturn(history(30, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(30, 0, 0));

        PriceBackfillResult r = service.backfillUsHistory(false, 50);

        assertThat(r.getSucceededInstruments()).isEqualTo(1);
        assertThat(r.getFailedInstruments()).isZero();
        assertThat(r.getTotalDaysInserted()).isEqualTo(30);
    }

    @Test
    @DisplayName("Yahoo 호출 실패 시 성공 둔갑 없이 해당 종목만 실패로 기록되고 나머지는 계속된다")
    void yahoo_실패_격리() {
        when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        Instrument bad = inst(1L, "BAD", "NASDAQ");
        Instrument good = inst(2L, "GOOD", "NYSE");
        when(instrumentRepository.findAllUsInstruments()).thenReturn(List.of(bad, good));
        when(yahooProvider.getDailyHistory("BAD", "1y")).thenThrow(new RuntimeException("429 Too Many Requests"));
        when(yahooProvider.getDailyHistory("GOOD", "1y")).thenReturn(history(10, 0));
        when(priceService.writeHistoricalCloses(any(), any(), any(), any())).thenReturn(outcome(10, 0, 0));

        PriceBackfillResult r = service.backfillUsHistory(true, 0);

        assertThat(r.getFailedInstruments()).isEqualTo(1);
        assertThat(r.getSucceededInstruments()).isEqualTo(1);
        assertThat(r.isSuccess()).isFalse();
        assertThat(r.getCoverage()).anySatisfy(c -> {
            assertThat(c.symbol()).isEqualTo("BAD");
            assertThat(c.fetchFailed()).isTrue();
            assertThat(c.error()).contains("429");
        });
        // 실패한 종목의 DB 쓰기는 호출되지 않는다.
        verify(priceService, never()).writeHistoricalCloses(eq(bad), any(), any(), any());
    }

    @Test
    @DisplayName("비-US 종목 id 를 지정 백필하면 Yahoo 미호출·제외 기록(skippedNonUs)")
    void 비US_id_제외() {
        Instrument kospi = inst(9L, "005930", "KOSPI");
        when(instrumentRepository.findAllById(List.of(9L))).thenReturn(List.of(kospi));

        PriceBackfillResult r = service.backfillUsHistory(List.of(9L));

        assertThat(r.getTotalInstruments()).isEqualTo(1);
        assertThat(r.getSkippedNonUs()).isEqualTo(1);
        assertThat(r.getSucceededInstruments()).isZero();
        assertThat(r.getCoverage()).singleElement()
                .satisfies(c -> assertThat(c.error()).contains("비-US").contains("KOSPI"));
        verify(yahooProvider, never()).getDailyHistory(anyString(), anyString());
        verify(priceService, never()).writeHistoricalCloses(any(), any(), any(), any());
    }

    @Test
    @DisplayName("빈 instrumentId 목록으로 지정 백필하면 대상 0건 결과를 반환한다")
    void 빈_id목록_0건() {
        PriceBackfillResult r = service.backfillUsHistory(List.of());

        assertThat(r.getTotalInstruments()).isZero();
        assertThat(r.getCoverage()).isEmpty();
        verify(instrumentRepository, never()).findAllById(any());
    }

    @Test
    @DisplayName("백필 실행 중 재호출은 실행되지 않고 alreadyRunning 으로 거절된다")
    void 동시가드_alreadyRunning() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        Instrument aapl = inst(1L, "AAPL", "NASDAQ");
        lenient().when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        lenient().when(instrumentRepository.findUsInstrumentsByCoverageAsc(any(), any(), any()))
                .thenReturn(List.of(aapl));
        lenient().when(yahooProvider.getDailyHistory(anyString(), eq("1y"))).thenAnswer(invocation -> {
            entered.countDown();
            release.await(2, TimeUnit.SECONDS);
            return history(1, 0);
        });
        lenient().when(priceService.writeHistoricalCloses(any(), any(), any(), any()))
                .thenReturn(outcome(1, 0, 0));

        Thread worker = new Thread(() -> service.backfillUsHistory(false, 10));
        worker.start();
        assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

        // 첫 호출이 락을 점유한 동안 둘째 호출은 즉시 거절된다.
        PriceBackfillResult second = service.backfillUsHistory(false, 10);
        assertThat(second.isAlreadyRunning()).isTrue();
        assertThat(second.isSuccess()).isFalse();

        release.countDown();
        worker.join(3000);
    }

    @Test
    @DisplayName("백필 중 예외가 나도 인-JVM 가드가 finally 로 해제되어 다음 호출이 막히지 않는다")
    void 예외시_finally_락해제() {
        lenient().when(resolver.todayIn(anyString(), any())).thenReturn(TODAY_NY);
        when(instrumentRepository.findAllUsInstruments())
                .thenThrow(new RuntimeException("boom"))
                .thenReturn(List.of());

        // 1차: 대상 선별에서 예외 → 호출 밖으로 전파되지만 finally 로 락 해제.
        assertThatThrownBy(() -> service.backfillUsHistory(true, 0))
                .isInstanceOf(RuntimeException.class);

        // 2차: 락이 풀렸으므로 alreadyRunning 이 아니라 정상 진행(대상 0건).
        PriceBackfillResult r = service.backfillUsHistory(true, 0);
        assertThat(r.isAlreadyRunning()).isFalse();
        assertThat(r.getTotalInstruments()).isZero();
    }
}
