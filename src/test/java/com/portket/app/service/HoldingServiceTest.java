package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.HoldingInput;
import com.portket.app.dto.HoldingListInqOutput;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.repository.ExchangeRateRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.service.HoldingPriceMetricsService;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("HoldingService 테스트")
class HoldingServiceTest {

    @Mock
    private InstrumentFinder instrumentFinder;

    @Mock
    private PortfolioFinder portfolioFinder;

    @Mock
    private HoldingRepository holdingRepository;

    @Mock
    private HoldingFinder holdingFinder;

    @Mock
    private ExchangeRateRepository exchangeRateRepository;

    @Mock
    private HoldingPriceMetricsService priceMetricsService;

    private HoldingService holdingService;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument testInstrument;
    private Holding testHolding;

    @BeforeEach
    void setUp() {
        holdingService = new HoldingService(instrumentFinder, portfolioFinder, holdingRepository,
                holdingFinder, new FxConversionService(exchangeRateRepository), priceMetricsService);
        testUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .build();

        testPortfolio = Portfolio.builder()
                .id(1L)
                .name("Test Portfolio")
                .user(testUser)
                .build();

        testInstrument = Instrument.builder()
                .id(1L)
                .ticker("AAPL")
                .name("Apple Inc.")
                .currentPrice(new BigDecimal("150.00"))
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        testHolding = Holding.builder()
                .id(1L)
                .portfolio(testPortfolio)
                .instrument(testInstrument)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("140.00"))
                .weight(new BigDecimal("100.00"))
                .build();
    }

    @Test
    @DisplayName("보유종목 저장 성공 - 신규 생성")
    void save_NewHolding_Success() {
        HoldingInput input = HoldingInput.builder()
                .portfolioName("Test Portfolio")
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("150.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(holdingFinder.getHoldingOrNullByPortfolioAndInstrument(testPortfolio, testInstrument)).thenReturn(null);
            when(holdingRepository.save(any(Holding.class))).thenReturn(testHolding);
            when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding));

            holdingService.save(input);

            verify(holdingRepository, times(1)).save(any(Holding.class));
        }
    }

    @Test
    @DisplayName("보유종목 저장 성공 - 기존 홀딩 업데이트 (매수)")
    void save_UpdateExisting_Buy() {
        HoldingInput input = HoldingInput.builder()
                .portfolioName("Test Portfolio")
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("5"))
                .averagePrice(new BigDecimal("160.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(holdingFinder.getHoldingOrNullByPortfolioAndInstrument(testPortfolio, testInstrument)).thenReturn(testHolding);
            when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding));

            holdingService.save(input);

            // 기존 홀딩이 있으므로 repository.save 호출하지 않음
            verify(holdingRepository, never()).save(any(Holding.class));
        }
    }

    @Test
    @DisplayName("보유종목 목록 조회 - 빈 포트폴리오")
    void list_EmptyPortfolio() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of());

            HoldingListInqOutput result = holdingService.list("Test Portfolio");

            assertThat(result).isNotNull();
            assertThat(result.getPortfolioName()).isEqualTo("Test Portfolio");
            assertThat(result.getData()).isEmpty();
        }
    }

    @Test
    @DisplayName("보유종목 목록 조회 - USD 종목")
    void list_WithUsdHoldings() {
        ExchangeRate usdKrw = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1300.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                    .thenReturn(List.of(usdKrw));

            HoldingListInqOutput result = holdingService.list("Test Portfolio");

            assertThat(result).isNotNull();
            assertThat(result.getPortfolioName()).isEqualTo("Test Portfolio");
            assertThat(result.getData()).hasSize(1);
            assertThat(result.getData().get(0).getTicker()).isEqualTo("AAPL");
        }
    }

    @Test
    @DisplayName("보유종목 목록 조회 - USDKRW 환율 N+1 쿼리 방지 (다수 홀딩에도 1회만 조회)")
    void list_UsdKrwRate_QueriedOnce() {
        Instrument instrument2 = Instrument.builder()
                .id(2L)
                .ticker("MSFT")
                .name("Microsoft Corp.")
                .currentPrice(new BigDecimal("400.00"))
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        Instrument instrument3 = Instrument.builder()
                .id(3L)
                .ticker("GOOGL")
                .name("Alphabet Inc.")
                .currentPrice(new BigDecimal("170.00"))
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        Holding holding2 = Holding.builder()
                .id(2L)
                .portfolio(testPortfolio)
                .instrument(instrument2)
                .quantity(new BigDecimal("5"))
                .averagePrice(new BigDecimal("380.00"))
                .weight(BigDecimal.ZERO)
                .build();

        Holding holding3 = Holding.builder()
                .id(3L)
                .portfolio(testPortfolio)
                .instrument(instrument3)
                .quantity(new BigDecimal("20"))
                .averagePrice(new BigDecimal("160.00"))
                .weight(BigDecimal.ZERO)
                .build();

        ExchangeRate usdKrw = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1300.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(holdingFinder.getListByPortfolio(testPortfolio))
                    .thenReturn(List.of(testHolding, holding2, holding3));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                    .thenReturn(List.of(usdKrw));

            HoldingListInqOutput result = holdingService.list("Test Portfolio");

            assertThat(result.getData()).hasSize(3);
            // USDKRW 환율 조회는 홀딩 개수와 무관하게 정확히 1회만 호출되어야 함
            verify(exchangeRateRepository, times(1))
                    .findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any());
            verify(exchangeRateRepository, never()).findByCurrencyPairAndRateDate(any(), any());
        }
    }

    @Test
    @DisplayName("총 수익률 계산 - 투자원금 기준 (원금 100 → 현재가 200 → 수익률 100%)")
    void list_ProfitRatio_CalculatedFromCost() {
        // 평단가 100, 수량 10, 현재가 200 → 원금 1000, 평가금 2000, 수익금 1000 → 수익률 100%
        Instrument instr = Instrument.builder()
                .id(10L).ticker("TEST").name("Test Stock")
                .currentPrice(new BigDecimal("200.00"))
                .currency(Currency.USD).market("NASDAQ").country("US")
                .build();
        Holding holding = Holding.builder()
                .id(10L).portfolio(testPortfolio).instrument(instr)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("100.00"))
                .weight(BigDecimal.ZERO)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(holding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                    .thenReturn(List.of(usdKrwRate(LocalDate.now())));

            HoldingListInqOutput result = holdingService.list("Test Portfolio");

            // 수익률 = 수익금(1000) / 투자원금(1000) × 100 = 100.00%
            assertThat(result.getProfitRatio()).isEqualByComparingTo(new BigDecimal("100.00"));
        }
    }

    @Test
    @DisplayName("총 수익률 계산 - 음수 케이스 (원금 100 → 현재가 50 → 수익률 -50%)")
    void list_ProfitRatio_NegativeCase() {
        // 평단가 100, 수량 10, 현재가 50 → 원금 1000, 평가금 500, 수익금 -500 → 수익률 -50%
        Instrument instr = Instrument.builder()
                .id(11L).ticker("DOWN").name("Down Stock")
                .currentPrice(new BigDecimal("50.00"))
                .currency(Currency.USD).market("NASDAQ").country("US")
                .build();
        Holding holding = Holding.builder()
                .id(11L).portfolio(testPortfolio).instrument(instr)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("100.00"))
                .weight(BigDecimal.ZERO)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Test Portfolio", testUser)).thenReturn(testPortfolio);
            when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(holding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                    .thenReturn(List.of(usdKrwRate(LocalDate.now())));

            HoldingListInqOutput result = holdingService.list("Test Portfolio");

            // 수익률 = 수익금(-500) / 투자원금(1000) × 100 = -50.00%
            assertThat(result.getProfitRatio()).isEqualByComparingTo(new BigDecimal("-50.00"));
        }
    }

    @Test
    @DisplayName("비중 재계산 - 단일 종목은 100%")
    void recalculateWeight_SingleHolding() {
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding));
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                .thenReturn(List.of(usdKrwRate(LocalDate.now())));
        testHolding.changeWeight(BigDecimal.ZERO);

        holdingService.recalculateWeight(testPortfolio);

        assertThat(testHolding.getWeight()).isEqualByComparingTo(new BigDecimal("100.00"));
    }

    @Test
    @DisplayName("비중 재계산 - 빈 포트폴리오")
    void recalculateWeight_EmptyPortfolio() {
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of());

        holdingService.recalculateWeight(testPortfolio);

        // 빈 포트폴리오는 에러 없이 완료
    }

    @Test
    @DisplayName("KRW와 USD 손익은 동일 통화로 환산한 뒤 합산하고 전일 환율을 사용한다")
    void list_MixedCurrencies_UsesFallbackAndConvertedProfit() {
        Holding korean = holding(2L, Currency.KRW, "130000", "65000", "1");
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding, korean));
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                .thenReturn(List.of(usdKrwRate(LocalDate.now().minusDays(1))));

        HoldingListInqOutput output = list();

        assertThat(output.isValuationComplete()).isTrue();
        assertThat(output.getTotalAmountUsd()).isEqualByComparingTo("1600");
        assertThat(output.getTotalAmountKrw()).isEqualByComparingTo("2080000");
        assertThat(output.getUsdEvaluatedProfit()).isEqualByComparingTo("150");
        assertThat(output.getProfitRatio()).isEqualByComparingTo("10.34");
        assertThat(output.getData().get(0).getWeight()).isEqualByComparingTo("93.75");
        assertThat(output.getData().get(1).getWeight()).isEqualByComparingTo("6.25");
    }

    @Test
    @DisplayName("환율이 없으면 KRW 평가를 0으로 속이지 않고 결측으로 반환한다")
    void list_MissingFx_LeavesKrwUnknownAndUsdAvailable() {
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding));

        HoldingListInqOutput output = list();

        assertThat(output.isValuationComplete()).isFalse();
        assertThat(output.getTotalAmountKrw()).isNull();
        assertThat(output.getProfitRatio()).isNull();
        assertThat(output.getTotalAmountUsd()).isEqualByComparingTo("1500");
        assertThat(output.getUsdEvaluatedProfit()).isEqualByComparingTo("100");
        assertThat(output.getData().get(0).isValuationComplete()).isFalse();
        assertThat(output.getData().get(0).getValuationReason()).isEqualTo("NO_FX");
        assertThat(output.getData().get(0).getEvaluatedAmountKrw()).isNull();
        assertThat(output.getData().get(0).getWeight()).isNull();
    }

    @Test
    @DisplayName("가격이 없는 종목을 손실 100%나 평가 0으로 합산하지 않는다")
    void list_MissingPrice_InvalidatesAggregate() {
        Holding unpriced = holding(2L, Currency.KRW, null, "65000", "1");
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding, unpriced));
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                .thenReturn(List.of(usdKrwRate(LocalDate.now())));

        HoldingListInqOutput output = list();

        assertThat(output.isValuationComplete()).isFalse();
        assertThat(output.getTotalAmountKrw()).isNull();
        assertThat(output.getTotalAmountUsd()).isNull();
        assertThat(output.getUsdEvaluatedProfit()).isNull();
        assertThat(output.getProfitRatio()).isNull();
        assertThat(output.getData().get(1).getValuationReason()).isEqualTo("NO_PRICE");
        assertThat(output.getData().get(1).getProfitAmount()).isNull();
        assertThat(output.getData().get(1).getProfitRatio()).isNull();
    }

    @Test
    @DisplayName("순수 KRW 보유는 환율 없이도 평가 가능하고 USD 총액만 결측이다")
    void list_KrwOnly_DoesNotRequireFxForKrwValuation() {
        Holding korean = holding(2L, Currency.KRW, "130000", "65000", "1");
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(korean));

        HoldingListInqOutput output = list();

        assertThat(output.isValuationComplete()).isTrue();
        assertThat(output.getTotalAmountKrw()).isEqualByComparingTo("130000");
        assertThat(output.getTotalAmountUsd()).isNull();
        assertThat(output.getUsdEvaluatedProfit()).isNull();
        assertThat(output.getProfitRatio()).isEqualByComparingTo("100");
    }

    @Test
    @DisplayName("청산된 종목의 가격이 없어도 실제 보유의 평가를 막지 않는다")
    void list_ZeroQuantity_DoesNotInvalidateValuation() {
        Holding closed = holding(2L, Currency.USD, null, "100", "0");
        Holding korean = holding(3L, Currency.KRW, "130000", "65000", "1");
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(closed, korean));

        HoldingListInqOutput output = list();

        assertThat(output.isValuationComplete()).isTrue();
        assertThat(output.getTotalAmountKrw()).isEqualByComparingTo("130000");
        assertThat(output.getData().get(0).isValuationComplete()).isTrue();
        assertThat(output.getData().get(0).getValuationReason()).isNull();
    }

    @Test
    @DisplayName("저장 비중도 KRW와 USD를 환산해 계산한다")
    void recalculateWeight_MixedCurrencies_UsesConvertedValues() {
        Holding korean = holding(2L, Currency.KRW, "130000", "65000", "1");
        when(holdingFinder.getListByPortfolio(testPortfolio)).thenReturn(List.of(testHolding, korean));
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                .thenReturn(List.of(usdKrwRate(LocalDate.now())));

        holdingService.recalculateWeight(testPortfolio);

        assertThat(testHolding.getWeight()).isEqualByComparingTo("93.75");
        assertThat(korean.getWeight()).isEqualByComparingTo("6.25");
    }

    @Test
    @DisplayName("보유하지 않은 종목의 첫 매도는 보유 생성 없이 거절한다")
    void save_FirstSell_RejectsWithoutCreatingHolding() {
        HoldingInput input = HoldingInput.builder().portfolioName(testPortfolio.getName())
                .ticker(testInstrument.getTicker()).transactionType(TransactionType.SELL)
                .quantity(new BigDecimal("1")).averagePrice(new BigDecimal("150")).build();
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(instrumentFinder.validTicker(testInstrument.getTicker())).thenReturn(testInstrument);

        assertThatThrownBy(() -> holdingService.save(input, testUser))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("보유 수량 부족");
        verify(holdingRepository, never()).save(any());
    }

    @Test
    @DisplayName("보유 없는 종목의 현금 배당은 보유 수량을 만들지 않는다")
    void save_FirstDividend_DoesNotCreateHolding() {
        HoldingInput input = HoldingInput.builder().portfolioName(testPortfolio.getName())
                .ticker(testInstrument.getTicker()).transactionType(TransactionType.DIVIDEND)
                .quantity(new BigDecimal("1")).averagePrice(new BigDecimal("5")).build();
        when(portfolioFinder.validOwner(testPortfolio.getName(), testUser)).thenReturn(testPortfolio);
        when(instrumentFinder.validTicker(testInstrument.getTicker())).thenReturn(testInstrument);

        holdingService.save(input, testUser);

        verify(holdingRepository, never()).save(any());
    }

    private HoldingListInqOutput list() {
        try (MockedStatic<SecurityUtils> security = mockStatic(SecurityUtils.class)) {
            security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            return holdingService.list(testPortfolio.getName());
        }
    }

    private ExchangeRate usdKrwRate(LocalDate date) {
        return ExchangeRate.builder().currencyPair("USDKRW").rateDate(date)
                .close(new BigDecimal("1300")).build();
    }

    private Holding holding(Long id, Currency currency, String price, String average, String quantity) {
        Instrument instrument = Instrument.builder().id(id).ticker("ASSET" + id).name("Asset " + id)
                .currency(currency).currentPrice(price == null ? null : new BigDecimal(price)).build();
        return Holding.builder().id(id).portfolio(testPortfolio).instrument(instrument)
                .quantity(new BigDecimal(quantity)).averagePrice(new BigDecimal(average))
                .weight(BigDecimal.ZERO).build();
    }
}
