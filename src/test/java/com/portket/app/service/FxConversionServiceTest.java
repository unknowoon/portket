package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.ExchangeRate;
import com.portket.app.repository.ExchangeRateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("FxConversionService 단위 테스트")
class FxConversionServiceTest {

    private ExchangeRateRepository exchangeRateRepository;
    private FxConversionService fxConversionService;

    @BeforeEach
    void setUp() {
        exchangeRateRepository = mock(ExchangeRateRepository.class);
        fxConversionService = new FxConversionService(exchangeRateRepository);
    }

    @Test
    @DisplayName("toKrw - KRW 금액은 변환 없이 그대로 반환")
    void krwIdentity() {
        BigDecimal result = fxConversionService.toKrw(new BigDecimal("1000"), Currency.KRW, Map.of());
        assertThat(result).isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("toKrw - USD → KRW, USDKRW close 만으로 환산")
    void usdToKrw() {
        Map<String, ExchangeRate> fx = Map.of("USDKRW", rate("USDKRW", "1300.0"));

        BigDecimal result = fxConversionService.toKrw(new BigDecimal("10"), Currency.USD, fx);

        // 10 USD * 1300 = 13000 KRW
        assertThat(result).isEqualByComparingTo("13000.00");
    }

    @Test
    @DisplayName("toKrw - EUR → KRW, EURUSD × USDKRW (EUR priority 낮음 → multiply)")
    void eurToKrw() {
        Map<String, ExchangeRate> fx = Map.of(
                "EURUSD", rate("EURUSD", "1.10"),
                "USDKRW", rate("USDKRW", "1300.0")
        );

        BigDecimal result = fxConversionService.toKrw(new BigDecimal("10"), Currency.EUR, fx);

        // 10 EUR × 1.10 USD/EUR = 11 USD → 11 × 1300 = 14300 KRW
        assertThat(result).isEqualByComparingTo("14300.00");
    }

    @Test
    @DisplayName("toKrw - JPY → KRW, USDJPY (JPY priority 높음 → divide)")
    void jpyToKrw() {
        Map<String, ExchangeRate> fx = Map.of(
                "USDJPY", rate("USDJPY", "150.0"),
                "USDKRW", rate("USDKRW", "1300.0")
        );

        BigDecimal result = fxConversionService.toKrw(new BigDecimal("1500"), Currency.JPY, fx);

        // 1500 JPY / 150 = 10 USD → 10 × 1300 = 13000 KRW
        assertThat(result).isEqualByComparingTo("13000.00");
    }

    @Test
    @DisplayName("toKrw - USDKRW 미존재 시 ZERO 반환 (fail-soft)")
    void missingUsdKrwReturnsZero() {
        BigDecimal result = fxConversionService.toKrw(new BigDecimal("10"), Currency.USD, Map.of());
        assertThat(result).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("toKrw - 중간 pair(USDJPY) 미존재 시 ZERO 반환")
    void missingCrossRateReturnsZero() {
        Map<String, ExchangeRate> fx = Map.of("USDKRW", rate("USDKRW", "1300.0"));
        BigDecimal result = fxConversionService.toKrw(new BigDecimal("100"), Currency.JPY, fx);
        assertThat(result).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("toKrw - null 금액은 ZERO 반환")
    void nullAmountReturnsZero() {
        BigDecimal result = fxConversionService.toKrw(null, Currency.USD, Map.of());
        assertThat(result).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("loadFxMap - USD 만 지정해도 USD/KRW 자동 포함")
    void loadFxMapIncludesKrwPairs() {
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                .thenReturn(List.of(rate("USDKRW", "1300.0")));

        Map<String, ExchangeRate> fx = fxConversionService.loadFxMap(EnumSet.of(Currency.USD));

        assertThat(fx).containsKey("USDKRW");
    }

    @Test
    @DisplayName("loadFxMap fallback - 오늘자 없어도 7일 내 최근 rate 를 선택")
    void loadFxMapUsesFallbackWithin7Days() {
        ExchangeRate threeDaysAgo = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now().minusDays(3))
                .close(new BigDecimal("1250.0"))
                .build();
        // Repository 는 rateDate DESC 정렬로 반환한다고 가정
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                .thenReturn(List.of(threeDaysAgo));

        Map<String, ExchangeRate> fx = fxConversionService.loadFxMap(EnumSet.of(Currency.USD));

        assertThat(fx).containsKey("USDKRW");
        assertThat(fx.get("USDKRW").getClose()).isEqualByComparingTo("1250.0");
    }

    @Test
    @DisplayName("loadFxMap fallback - 7일을 초과하면 선택 안 함")
    void loadFxMapIgnoresBeyond7Days() {
        ExchangeRate stale = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now().minusDays(30))
                .close(new BigDecimal("1100.0"))
                .build();
        when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                .thenReturn(List.of(stale));

        Map<String, ExchangeRate> fx = fxConversionService.loadFxMap(EnumSet.of(Currency.USD));

        assertThat(fx).doesNotContainKey("USDKRW");
    }

    @Test
    @DisplayName("USD 환산은 KRW 나눗셈과 EUR 곱셈을 같은 규칙으로 처리한다")
    void toUsd_ConvertsBothPairDirections() {
        Map<String, ExchangeRate> fx = Map.of(
                "USDKRW", rate("USDKRW", "1300"),
                "EURUSD", rate("EURUSD", "1.10"));

        assertThat(fxConversionService.toUsdOrEmpty(new BigDecimal("130000"), Currency.KRW, fx))
                .hasValueSatisfying(value -> assertThat(value).isEqualByComparingTo("100"));
        assertThat(fxConversionService.toUsdOrEmpty(new BigDecimal("10"), Currency.EUR, fx))
                .hasValueSatisfying(value -> assertThat(value).isEqualByComparingTo("11"));
    }

    @Test
    @DisplayName("USD 환산의 결측과 잘못된 환율은 실제 0과 구분한다")
    void toUsd_MissingOrInvalidRate_IsEmpty() {
        assertThat(fxConversionService.toUsdOrEmpty(new BigDecimal("10"), Currency.KRW, Map.of()))
                .isEmpty();
        assertThat(fxConversionService.toUsdOrEmpty(new BigDecimal("10"), Currency.KRW,
                Map.of("USDKRW", rate("USDKRW", "-1300")))).isEmpty();
        assertThat(fxConversionService.toUsdOrEmpty(BigDecimal.ZERO, Currency.USD, Map.of()))
                .contains(BigDecimal.ZERO);
        assertThat(fxConversionService.toUsdOrEmpty(new BigDecimal("10"), null, Map.of())).isEmpty();
    }

    private static ExchangeRate rate(String pair, String close) {
        return ExchangeRate.builder()
                .currencyPair(pair)
                .rateDate(LocalDate.now())
                .close(new BigDecimal(close))
                .build();
    }
}
