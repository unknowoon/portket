package com.portket.app.service.impl;

import com.portket.app.constant.Currency;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.jooq.ClosingPriceJooqQuery;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.PriceProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 가격 수집 회귀 가드.
 *
 * 잡는 실패 양상은 세 가지다.
 *  - 단일 수집이 현재가·일별 이력 저장소 중 한쪽만 채워, 요약 평가가 읽는
 *    현재가가 비어 평가액이 조용히 0 이 되는 퇴행.
 *  - 외부 시세 소스가 실패(빈 결과/예외)하는데도 결과가 "성공"으로 보고되어
 *    빈 데이터가 조용히 흘러가는 silent success 퇴행.
 *  - 날짜 좌표계 통일(거래소 현지 거래일) cutover 후, 좌표 비대상(UPBIT/FOREX)
 *    종목의 이력 write 가 중단되어 NAV·일변동·기간수익률이 동결되는 퇴행.
 *
 * 순수 Mockito 단위 테스트: 협력 객체 경계에서 동작을 고정한다.
 */
@DisplayName("가격 수집 회귀 가드")
class PriceCollectionRegressionTest {

    // 좌표 리졸버가 산출하는 write 날짜(고정) — 저장소 스텁과 정합을 맞추는 데 쓴다.
    private static final LocalDate WRITE_DATE = LocalDate.of(2026, 6, 30); // NASDAQ 거래일(화)
    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), ZoneId.of("Asia/Seoul"));

    private static Instrument mockInstrument(Long id, String ticker, String market, Currency currency) {
        Instrument i = mock(Instrument.class);
        lenient().when(i.getId()).thenReturn(id);
        lenient().when(i.getTicker()).thenReturn(ticker);
        lenient().when(i.getMarket()).thenReturn(market);
        lenient().when(i.getCurrency()).thenReturn(currency);
        return i;
    }

    @Nested
    @DisplayName("단일 수집이 현재가와 일별 이력을 둘 다 채운다")
    class BothPriceStoresMustBeWritten {

        @Test
        @DisplayName("updateAllPrices 1회 → Instrument.currentPrice 갱신 + PriceHistory 저장 둘 다 발생")
        void singleCollectionWritesCurrentPriceAndHistory() {
            // arrange
            InstrumentRepository instrumentRepo = mock(InstrumentRepository.class);
            PriceHistoryRepository historyRepo = mock(PriceHistoryRepository.class);
            PriceProvider yahoo = mock(PriceProvider.class);
            MarketTradingDayResolver resolver = mock(MarketTradingDayResolver.class);
            PriceServiceImpl service = new PriceServiceImpl(
                    List.of(yahoo), instrumentRepo, historyRepo,
                    mock(ClosingPriceJooqQuery.class), resolver, FIXED_CLOCK);

            Instrument apple = mockInstrument(2L, "AAPL", "NASDAQ", Currency.USD);
            when(instrumentRepo.findAll()).thenReturn(List.of(apple));
            when(yahoo.isEnabled()).thenReturn(true);
            when(yahoo.supports("AAPL")).thenReturn(true);
            when(yahoo.getPrices(List.of("AAPL")))
                    .thenReturn(Map.of("AAPL", new BigDecimal("190.50")));
            // 좌표 리졸버 산출 writeDate 로 저장소 스텁을 정합(과거 LocalDate.now() 스텁을 대체)
            when(resolver.resolveWriteDate("NASDAQ", FIXED_CLOCK)).thenReturn(WRITE_DATE);
            when(historyRepo.findByInstrumentIdAndPriceDate(2L, WRITE_DATE))
                    .thenReturn(Optional.empty());
            when(historyRepo.save(any(PriceHistory.class))).thenAnswer(inv -> inv.getArgument(0));

            // act
            PriceUpdateResult result = service.updateAllPrices();

            // assert — 두 저장소 동시 적재가 회귀 가드의 핵심
            assertThat(result.getSuccessCount()).isEqualTo(1);
            verify(apple).updateCurrentPrice(new BigDecimal("190.50"));       // 현재가 저장소
            verify(historyRepo, atLeastOnce()).save(any(PriceHistory.class)); // 일별 이력 저장소
        }
    }

    @Nested
    @DisplayName("좌표 비대상(UPBIT) 종목도 이력 write 를 계속한다")
    class CryptoHistoryWriteMustContinue {

        @Test
        @DisplayName("UPBIT 단독 종목 updateAllPrices → historyRepo.save 에 캡처된 종목이 정확히 UPBIT")
        void upbitInstrumentStillWritesHistory() {
            InstrumentRepository instrumentRepo = mock(InstrumentRepository.class);
            PriceHistoryRepository historyRepo = mock(PriceHistoryRepository.class);
            PriceProvider upbit = mock(PriceProvider.class);
            MarketTradingDayResolver resolver = mock(MarketTradingDayResolver.class);
            PriceServiceImpl service = new PriceServiceImpl(
                    List.of(upbit), instrumentRepo, historyRepo,
                    mock(ClosingPriceJooqQuery.class), resolver, FIXED_CLOCK);

            // UPBIT 단독 리스트 — US write 로 우연히 통과하지 않도록 크립토만 격리 검증
            Instrument btc = mockInstrument(9L, "KRW-BTC", "UPBIT", Currency.KRW);
            when(instrumentRepo.findAll()).thenReturn(List.of(btc));
            when(upbit.isEnabled()).thenReturn(true);
            when(upbit.supports("UPBIT:KRW-BTC")).thenReturn(true);
            when(upbit.getPrices(List.of("UPBIT:KRW-BTC")))
                    .thenReturn(Map.of("UPBIT:KRW-BTC", new BigDecimal("50000000")));
            // 좌표 비대상(zoneOf empty) → 현행 LocalDate.now() 좌표 유지, write 는 중단되지 않는다
            LocalDate cryptoWriteDate = LocalDate.now();
            when(resolver.resolveWriteDate("UPBIT", FIXED_CLOCK)).thenReturn(cryptoWriteDate);
            when(historyRepo.findByInstrumentIdAndPriceDate(9L, cryptoWriteDate))
                    .thenReturn(Optional.empty());
            when(historyRepo.save(any(PriceHistory.class))).thenAnswer(inv -> inv.getArgument(0));

            service.updateAllPrices();

            // 캡처된 이력 행의 종목이 UPBIT 임을 단언 — 좌표 게이트가 크립토 write 를 끊지 않음을 잠근다
            ArgumentCaptor<PriceHistory> captor = ArgumentCaptor.forClass(PriceHistory.class);
            verify(historyRepo, atLeastOnce()).save(captor.capture());
            assertThat(captor.getValue().getInstrument().getMarket()).isEqualTo("UPBIT");
        }
    }

    @Nested
    @DisplayName("외부 시세 실패가 조용한 성공으로 둔갑하지 않는다")
    class ExternalPriceFailureMustSurface {

        @Test
        @DisplayName("시세 공급자가 가격을 못 주면 successCount 부풀지 않고 실패로 표시")
        void priceProviderReturnsNothing_resultMarksFailure() {
            InstrumentRepository instrumentRepo = mock(InstrumentRepository.class);
            PriceHistoryRepository historyRepo = mock(PriceHistoryRepository.class);
            PriceProvider yahoo = mock(PriceProvider.class);
            MarketTradingDayResolver resolver = mock(MarketTradingDayResolver.class);
            PriceServiceImpl service = new PriceServiceImpl(
                    List.of(yahoo), instrumentRepo, historyRepo,
                    mock(ClosingPriceJooqQuery.class), resolver, FIXED_CLOCK);

            Instrument apple = mockInstrument(2L, "AAPL", "NASDAQ", Currency.USD);
            when(instrumentRepo.findAll()).thenReturn(List.of(apple));
            when(yahoo.isEnabled()).thenReturn(true);
            when(yahoo.supports("AAPL")).thenReturn(true);
            // 외부 소스 실패 주입: 빈 맵 반환(타임아웃/장애로 가격 미수신)
            when(yahoo.getPrices(List.of("AAPL"))).thenReturn(Map.of());

            PriceUpdateResult result = service.updateAllPrices();

            assertThat(result.isSuccess())
                    .as("외부 시세 미수신인데 success 로 보고됨 — silent success 회귀")
                    .isFalse();
            assertThat(result.getSuccessCount()).isZero();
            assertThat(result.getFailedCount()).isEqualTo(1);
            assertThat(result.getFailedSymbols()).contains("AAPL");
            verify(apple, never()).updateCurrentPrice(any()); // 가짜 0 가격 주입 금지
        }

        @Test
        @DisplayName("시세 공급자가 예외를 던져도 잡 결과는 실패로 표시(예외 삼킴 후 성공 보고 금지)")
        void priceProviderThrows_resultMarksFailure() {
            InstrumentRepository instrumentRepo = mock(InstrumentRepository.class);
            PriceHistoryRepository historyRepo = mock(PriceHistoryRepository.class);
            PriceProvider yahoo = mock(PriceProvider.class);
            MarketTradingDayResolver resolver = mock(MarketTradingDayResolver.class);
            PriceServiceImpl service = new PriceServiceImpl(
                    List.of(yahoo), instrumentRepo, historyRepo,
                    mock(ClosingPriceJooqQuery.class), resolver, FIXED_CLOCK);

            Instrument apple = mockInstrument(2L, "AAPL", "NASDAQ", Currency.USD);
            when(instrumentRepo.findAll()).thenReturn(List.of(apple));
            when(yahoo.isEnabled()).thenReturn(true);
            when(yahoo.supports("AAPL")).thenReturn(true);
            when(yahoo.getPrices(anyList()))
                    .thenThrow(new RuntimeException("Yahoo 5xx — 외부 장애 주입"));

            PriceUpdateResult result = service.updateAllPrices();

            assertThat(result.isSuccess())
                    .as("외부 소스 예외인데 success 로 보고됨 — silent success 회귀")
                    .isFalse();
            assertThat(result.getSuccessCount()).isZero();
            assertThat(result.getFailedCount()).isEqualTo(1);
        }
    }
}
