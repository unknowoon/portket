package com.portket.app.service;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.jooq.ClosingPriceJooqQuery;
import com.portket.app.service.impl.PriceServiceImpl;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.PriceProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
@DisplayName("가격 서비스 테스트")
class PriceServiceTest {

    @Mock
    private InstrumentRepository instrumentRepository;

    @Mock
    private com.portket.app.repository.PriceHistoryRepository priceHistoryRepository;

    @Mock
    private PriceProvider upbitProvider;

    @Mock
    private PriceProvider yahooProvider;

    @Mock
    private PriceProvider exchangeProvider;

    @Mock
    private MarketTradingDayResolver resolver;

    private PriceService priceService;

    @BeforeEach
    void setUp() {
        List<PriceProvider> providers = Arrays.asList(upbitProvider, yahooProvider, exchangeProvider);
        // 좌표 리졸버는 이 스위트의 검증 대상이 아니므로 스텁 없이 주입(성공/실패 카운트 로직만 검증).
        // resolveWriteDate 미스텁 시 null 좌표로 upsert 되나 mock 저장소라 무해하며 카운트에 영향 없음.
        Clock clock = Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), ZoneId.of("Asia/Seoul"));
        priceService = new PriceServiceImpl(
                providers, instrumentRepository, priceHistoryRepository,
                mock(ClosingPriceJooqQuery.class), resolver, clock);
    }

    @Test
    @DisplayName("단일 심볼 가격 조회 성공")
    void getPrice_Success() {
        // given
        String symbol = "AAPL";
        BigDecimal expectedPrice = new BigDecimal("150.00");

        when(upbitProvider.isEnabled()).thenReturn(true);
        when(upbitProvider.supports(symbol)).thenReturn(false);
        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports(symbol)).thenReturn(true);
        when(yahooProvider.getPrice(symbol)).thenReturn(expectedPrice);

        // when
        BigDecimal actualPrice = priceService.getPrice(symbol);

        // then
        assertThat(actualPrice).isEqualTo(expectedPrice);
        verify(yahooProvider).getPrice(symbol);
    }

    @Test
    @DisplayName("지원하는 Provider가 없는 경우 예외 발생")
    void getPrice_NoProviderFound() {
        // given
        String symbol = "UNKNOWN";

        when(upbitProvider.isEnabled()).thenReturn(true);
        when(upbitProvider.supports(symbol)).thenReturn(false);
        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports(symbol)).thenReturn(false);
        when(exchangeProvider.isEnabled()).thenReturn(true);
        when(exchangeProvider.supports(symbol)).thenReturn(false);

        // when & then
        assertThatThrownBy(() -> priceService.getPrice(symbol))
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("No provider found or all providers failed");
    }

    @Test
    @DisplayName("여러 심볼 가격 일괄 조회 성공")
    void getPrices_Success() {
        // given
        List<String> symbols = Arrays.asList("UPBIT:KRW-BTC", "AAPL", "USDKRW");
        Map<String, BigDecimal> expectedPrices = new HashMap<>();
        expectedPrices.put("UPBIT:KRW-BTC", new BigDecimal("50000000"));
        expectedPrices.put("AAPL", new BigDecimal("150.00"));
        expectedPrices.put("USDKRW", new BigDecimal("1300.00"));

        // Upbit Provider 설정
        when(upbitProvider.isEnabled()).thenReturn(true);
        when(upbitProvider.supports("UPBIT:KRW-BTC")).thenReturn(true);
        when(upbitProvider.supports("AAPL")).thenReturn(false);
        when(upbitProvider.supports("USDKRW")).thenReturn(false);
        Map<String, BigDecimal> upbitResult = new HashMap<>();
        upbitResult.put("UPBIT:KRW-BTC", new BigDecimal("50000000"));
        when(upbitProvider.getPrices(Arrays.asList("UPBIT:KRW-BTC"))).thenReturn(upbitResult);

        // Yahoo Provider 설정
        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports("AAPL")).thenReturn(true);
        when(yahooProvider.supports("USDKRW")).thenReturn(false);
        Map<String, BigDecimal> yahooResult = new HashMap<>();
        yahooResult.put("AAPL", new BigDecimal("150.00"));
        when(yahooProvider.getPrices(Arrays.asList("AAPL"))).thenReturn(yahooResult);

        // Exchange Provider 설정
        when(exchangeProvider.isEnabled()).thenReturn(true);
        when(exchangeProvider.supports("USDKRW")).thenReturn(true);
        Map<String, BigDecimal> exchangeResult = new HashMap<>();
        exchangeResult.put("USDKRW", new BigDecimal("1300.00"));
        when(exchangeProvider.getPrices(Arrays.asList("USDKRW"))).thenReturn(exchangeResult);

        // when
        Map<String, BigDecimal> actualPrices = priceService.getPrices(symbols);

        // then
        assertThat(actualPrices).hasSize(3);
        assertThat(actualPrices).containsExactlyInAnyOrderEntriesOf(expectedPrices);
    }

    @Test
    @DisplayName("모든 Instrument 가격 업데이트 성공")
    void updateAllPrices_Success() {
        // given
        Instrument btc = createMockInstrument(1L, "Bitcoin", "KRW-BTC", "UPBIT");
        Instrument apple = createMockInstrument(2L, "Apple Inc.", "AAPL", "NASDAQ");

        List<Instrument> instruments = Arrays.asList(btc, apple);
        when(instrumentRepository.findAll()).thenReturn(instruments);

        // Provider 설정
        lenient().when(upbitProvider.isEnabled()).thenReturn(true);
        lenient().when(upbitProvider.supports("UPBIT:KRW-BTC")).thenReturn(true);
        lenient().when(upbitProvider.supports("AAPL")).thenReturn(false);
        lenient().when(upbitProvider.getPrices(Arrays.asList("UPBIT:KRW-BTC")))
            .thenReturn(Map.of("UPBIT:KRW-BTC", new BigDecimal("50000000")));

        lenient().when(yahooProvider.isEnabled()).thenReturn(true);
        lenient().when(yahooProvider.supports("UPBIT:KRW-BTC")).thenReturn(false);
        lenient().when(yahooProvider.supports("AAPL")).thenReturn(true);
        lenient().when(yahooProvider.getPrices(Arrays.asList("AAPL")))
            .thenReturn(Map.of("AAPL", new BigDecimal("150.00")));

        lenient().when(exchangeProvider.isEnabled()).thenReturn(true);
        lenient().when(exchangeProvider.supports("UPBIT:KRW-BTC")).thenReturn(false);
        lenient().when(exchangeProvider.supports("AAPL")).thenReturn(false);

        // when
        PriceUpdateResult result = priceService.updateAllPrices();

        // then — 두 심볼 모두 지원되는 provider 가 존재하므로 전원 성공 예상
        assertThat(result.getTotalCount()).isEqualTo(2);
        assertThat(result.getSuccessCount()).isEqualTo(2);
        assertThat(result.getFailedCount()).isZero();
        assertThat(result.getFailedSymbols()).isEmpty();
    }

    @Test
    @DisplayName("일부 Instrument 가격 업데이트 실패")
    void updateAllPrices_PartialFailure() {
        // given
        Instrument btc = createMockInstrument(1L, "Bitcoin", "KRW-BTC", "UPBIT");
        Instrument unknown = createMockInstrument(2L, "Unknown", "UNKNOWN", "UNKNOWN");

        List<Instrument> instruments = Arrays.asList(btc, unknown);
        when(instrumentRepository.findAll()).thenReturn(instruments);

        // Provider 설정 (UNKNOWN 심볼은 지원하지 않음)  
        lenient().when(upbitProvider.isEnabled()).thenReturn(true);
        lenient().when(upbitProvider.supports("UPBIT:KRW-BTC")).thenReturn(true);
        lenient().when(upbitProvider.supports("UNKNOWN")).thenReturn(false);
        lenient().when(upbitProvider.getPrices(Arrays.asList("UPBIT:KRW-BTC")))
            .thenReturn(Map.of("UPBIT:KRW-BTC", new BigDecimal("50000000")));

        lenient().when(yahooProvider.isEnabled()).thenReturn(true);
        lenient().when(yahooProvider.supports("UPBIT:KRW-BTC")).thenReturn(false);
        lenient().when(yahooProvider.supports("UNKNOWN")).thenReturn(false);

        lenient().when(exchangeProvider.isEnabled()).thenReturn(true);
        lenient().when(exchangeProvider.supports("UPBIT:KRW-BTC")).thenReturn(false);
        lenient().when(exchangeProvider.supports("UNKNOWN")).thenReturn(false);

        // when
        PriceUpdateResult result = priceService.updateAllPrices();

        // then — BTC 는 upbit 가 처리, UNKNOWN 은 어느 provider 도 supports=false → 1/1 부분 실패
        assertThat(result.getTotalCount()).isEqualTo(2);
        assertThat(result.getSuccessCount()).isEqualTo(1);
        assertThat(result.getFailedCount()).isEqualTo(1);
        assertThat(result.getFailedSymbols()).containsExactly("UNKNOWN");
    }

    // ===================== 새 테스트 (기존 5개 이후 추가) =====================

    @Test
    @DisplayName("KOSPI market → ticker + '.KS' 심볼 생성 검증")
    void updatePrices_KospiMarket_BuildsKsSuffix() {
        // given
        Instrument samsung = createMockInstrument(1L, "삼성전자", "005930", "KOSPI");
        when(instrumentRepository.findAll()).thenReturn(List.of(samsung));

        lenient().when(upbitProvider.isEnabled()).thenReturn(true);
        lenient().when(upbitProvider.supports("005930.KS")).thenReturn(false);

        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports("005930.KS")).thenReturn(true);
        when(yahooProvider.getPrices(List.of("005930.KS")))
            .thenReturn(Map.of("005930.KS", new BigDecimal("72000")));

        lenient().when(exchangeProvider.isEnabled()).thenReturn(true);
        lenient().when(exchangeProvider.supports("005930.KS")).thenReturn(false);

        // when
        PriceUpdateResult result = priceService.updateAllPrices();

        // then
        assertThat(result.getSuccessCount()).isEqualTo(1);
        verify(yahooProvider).getPrices(List.of("005930.KS"));
        verify(samsung).updateCurrentPrice(new BigDecimal("72000"));
    }

    @Test
    @DisplayName("KOSDAQ market → ticker + '.KQ' 심볼 생성 검증")
    void updatePrices_KosdaqMarket_BuildsKqSuffix() {
        // given
        Instrument kakaoGames = createMockInstrument(1L, "카카오게임즈", "293490", "KOSDAQ");
        when(instrumentRepository.findAll()).thenReturn(List.of(kakaoGames));

        lenient().when(upbitProvider.isEnabled()).thenReturn(true);
        lenient().when(upbitProvider.supports("293490.KQ")).thenReturn(false);

        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports("293490.KQ")).thenReturn(true);
        when(yahooProvider.getPrices(List.of("293490.KQ")))
            .thenReturn(Map.of("293490.KQ", new BigDecimal("25000")));

        lenient().when(exchangeProvider.isEnabled()).thenReturn(true);
        lenient().when(exchangeProvider.supports("293490.KQ")).thenReturn(false);

        // when
        PriceUpdateResult result = priceService.updateAllPrices();

        // then
        assertThat(result.getSuccessCount()).isEqualTo(1);
        verify(yahooProvider).getPrices(List.of("293490.KQ"));
        verify(kakaoGames).updateCurrentPrice(new BigDecimal("25000"));
    }

    @Test
    @DisplayName("FOREX market → 'EXCHANGE:' + ticker 심볼 생성 검증")
    void updatePrices_ForexMarket_BuildsExchangePrefix() {
        // given
        Instrument usdkrw = createMockInstrument(1L, "달러/원", "USDKRW", "FOREX");
        when(instrumentRepository.findAll()).thenReturn(List.of(usdkrw));

        lenient().when(upbitProvider.isEnabled()).thenReturn(true);
        lenient().when(upbitProvider.supports("EXCHANGE:USDKRW")).thenReturn(false);

        lenient().when(yahooProvider.isEnabled()).thenReturn(true);
        lenient().when(yahooProvider.supports("EXCHANGE:USDKRW")).thenReturn(false);

        when(exchangeProvider.isEnabled()).thenReturn(true);
        when(exchangeProvider.supports("EXCHANGE:USDKRW")).thenReturn(true);
        when(exchangeProvider.getPrices(List.of("EXCHANGE:USDKRW")))
            .thenReturn(Map.of("EXCHANGE:USDKRW", new BigDecimal("1350.50")));

        // when
        PriceUpdateResult result = priceService.updateAllPrices();

        // then
        assertThat(result.getSuccessCount()).isEqualTo(1);
        verify(exchangeProvider).getPrices(List.of("EXCHANGE:USDKRW"));
        verify(usdkrw).updateCurrentPrice(new BigDecimal("1350.50"));
    }

    @Test
    @DisplayName("getPrice() 첫 provider 예외 시 fallback 성공")
    void getPrice_FirstProviderFails_FallbackSucceeds() {
        // given
        String symbol = "AAPL";
        BigDecimal expectedPrice = new BigDecimal("155.00");

        when(upbitProvider.isEnabled()).thenReturn(true);
        when(upbitProvider.supports(symbol)).thenReturn(true);
        when(upbitProvider.getPrice(symbol)).thenThrow(new RuntimeException("Upbit API 오류"));

        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports(symbol)).thenReturn(true);
        when(yahooProvider.getPrice(symbol)).thenReturn(expectedPrice);

        // when
        BigDecimal actualPrice = priceService.getPrice(symbol);

        // then
        assertThat(actualPrice).isEqualTo(expectedPrice);
        verify(upbitProvider).getPrice(symbol);
        verify(yahooProvider).getPrice(symbol);
    }

    @Test
    @DisplayName("getPrice() 모든 provider 예외 시 RuntimeException")
    void getPrice_AllProvidersFail_ThrowsRuntimeException() {
        // given
        String symbol = "FAIL";

        when(upbitProvider.isEnabled()).thenReturn(true);
        when(upbitProvider.supports(symbol)).thenReturn(true);
        when(upbitProvider.getPrice(symbol)).thenThrow(new RuntimeException("Upbit 실패"));

        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports(symbol)).thenReturn(true);
        when(yahooProvider.getPrice(symbol)).thenThrow(new RuntimeException("Yahoo 실패"));

        when(exchangeProvider.isEnabled()).thenReturn(true);
        when(exchangeProvider.supports(symbol)).thenReturn(true);
        when(exchangeProvider.getPrice(symbol)).thenThrow(new RuntimeException("Exchange 실패"));

        // when & then
        assertThatThrownBy(() -> priceService.getPrice(symbol))
            .isInstanceOf(RuntimeException.class)
            .hasMessageContaining("No provider found or all providers failed");
    }

    @Test
    @DisplayName("getPrice() disabled provider 스킵")
    void getPrice_DisabledProviderSkipped() {
        // given
        String symbol = "AAPL";
        BigDecimal expectedPrice = new BigDecimal("160.00");

        when(upbitProvider.isEnabled()).thenReturn(false); // disabled

        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports(symbol)).thenReturn(true);
        when(yahooProvider.getPrice(symbol)).thenReturn(expectedPrice);

        // when
        BigDecimal actualPrice = priceService.getPrice(symbol);

        // then
        assertThat(actualPrice).isEqualTo(expectedPrice);
        verify(upbitProvider, never()).supports(anyString());
        verify(upbitProvider, never()).getPrice(anyString());
    }

    @Test
    @DisplayName("getPrices() disabled provider 스킵")
    void getPrices_DisabledProviderSkipped() {
        // given
        List<String> symbols = List.of("AAPL");

        when(upbitProvider.isEnabled()).thenReturn(false); // disabled

        when(yahooProvider.isEnabled()).thenReturn(true);
        when(yahooProvider.supports("AAPL")).thenReturn(true);
        when(yahooProvider.getPrices(List.of("AAPL")))
            .thenReturn(Map.of("AAPL", new BigDecimal("150.00")));

        lenient().when(exchangeProvider.isEnabled()).thenReturn(true);
        lenient().when(exchangeProvider.supports("AAPL")).thenReturn(false);

        // when
        Map<String, BigDecimal> result = priceService.getPrices(symbols);

        // then
        assertThat(result).containsEntry("AAPL", new BigDecimal("150.00"));
        verify(upbitProvider, never()).supports(anyString());
        verify(upbitProvider, never()).getPrices(anyList());
    }

    @Test
    @DisplayName("updatePrices(List<Long>) 정상 동작")
    void updatePrices_ByIds_Success() {
        // given
        Instrument btc = createMockInstrument(1L, "Bitcoin", "KRW-BTC", "UPBIT");
        Instrument apple = createMockInstrument(2L, "Apple Inc.", "AAPL", "NASDAQ");

        List<Long> ids = List.of(1L, 2L);
        when(instrumentRepository.findAllById(ids)).thenReturn(List.of(btc, apple));

        lenient().when(upbitProvider.isEnabled()).thenReturn(true);
        lenient().when(upbitProvider.supports("UPBIT:KRW-BTC")).thenReturn(true);
        lenient().when(upbitProvider.supports("AAPL")).thenReturn(false);
        lenient().when(upbitProvider.getPrices(List.of("UPBIT:KRW-BTC")))
            .thenReturn(Map.of("UPBIT:KRW-BTC", new BigDecimal("50000000")));

        lenient().when(yahooProvider.isEnabled()).thenReturn(true);
        lenient().when(yahooProvider.supports("UPBIT:KRW-BTC")).thenReturn(false);
        lenient().when(yahooProvider.supports("AAPL")).thenReturn(true);
        lenient().when(yahooProvider.getPrices(List.of("AAPL")))
            .thenReturn(Map.of("AAPL", new BigDecimal("150.00")));

        lenient().when(exchangeProvider.isEnabled()).thenReturn(true);
        lenient().when(exchangeProvider.supports("UPBIT:KRW-BTC")).thenReturn(false);
        lenient().when(exchangeProvider.supports("AAPL")).thenReturn(false);

        // when
        PriceUpdateResult result = priceService.updatePrices(ids);

        // then
        assertThat(result.getTotalCount()).isEqualTo(2);
        assertThat(result.getSuccessCount()).isEqualTo(2);
        assertThat(result.getFailedCount()).isEqualTo(0);
        verify(instrumentRepository).findAllById(ids);
        verify(btc).updateCurrentPrice(new BigDecimal("50000000"));
        verify(apple).updateCurrentPrice(new BigDecimal("150.00"));
    }

    @Test
    @DisplayName("updateAllPrices() 빈 instrument 목록")
    void updateAllPrices_EmptyInstrumentList() {
        // given
        when(instrumentRepository.findAll()).thenReturn(List.of());

        // when
        PriceUpdateResult result = priceService.updateAllPrices();

        // then
        assertThat(result.getTotalCount()).isEqualTo(0);
        assertThat(result.getSuccessCount()).isEqualTo(0);
        assertThat(result.getFailedCount()).isEqualTo(0);
        assertThat(result.getFailedSymbols()).isEmpty();
        // providers의 isEnabled()는 호출될 수 있지만, getPrices/getPrice는 호출되지 않아야 함
        verify(upbitProvider, never()).getPrice(anyString());
        verify(upbitProvider, never()).getPrices(anyList());
        verify(yahooProvider, never()).getPrice(anyString());
        verify(yahooProvider, never()).getPrices(anyList());
        verify(exchangeProvider, never()).getPrice(anyString());
        verify(exchangeProvider, never()).getPrices(anyList());
    }

    // ===================== 헬퍼 메서드 =====================

    private Instrument createMockInstrument(Long id, String name, String ticker, String market) {
        Instrument instrument = mock(Instrument.class);
        lenient().when(instrument.getId()).thenReturn(id);
        lenient().when(instrument.getName()).thenReturn(name);
        lenient().when(instrument.getTicker()).thenReturn(ticker);
        lenient().when(instrument.getMarket()).thenReturn(market);
        return instrument;
    }
}
