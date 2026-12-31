package com.portket.app.service;

import com.portket.app.dto.record.PublicQuoteListOutput;
import com.portket.app.service.provider.MarketQuote;
import com.portket.app.service.provider.YahooFinancePriceProvider;
import com.portket.config.PublicQuoteProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DisplayName("공개 시세 조회")
class PublicQuoteServiceTest {

    private static final List<PublicQuoteProperties.Symbol> SYMBOLS = List.of(
            new PublicQuoteProperties.Symbol("^KS11", "KOSPI"),
            new PublicQuoteProperties.Symbol("KRW=X", "USD/KRW")
    );

    private PublicQuoteService serviceWith(PublicQuoteProperties properties,
                                           YahooFinancePriceProvider provider) {
        return new PublicQuoteService(provider, properties);
    }

    @Test
    @DisplayName("등록된 심볼의 현재가와 전일 대비 변동률을 반환한다")
    void returnsConfiguredSymbols() {
        YahooFinancePriceProvider provider = mock(YahooFinancePriceProvider.class);
        when(provider.getQuote("^KS11")).thenReturn(
                new MarketQuote("^KS11", new BigDecimal("2640.00"), new BigDecimal("2600.00"), "KRW"));
        when(provider.getQuote("KRW=X")).thenReturn(
                new MarketQuote("KRW=X", new BigDecimal("1400.00"), new BigDecimal("1410.00"), "KRW"));

        PublicQuoteListOutput out = serviceWith(
                new PublicQuoteProperties(true, 300, SYMBOLS), provider).quotes();

        assertThat(out.quotes()).hasSize(2);
        assertThat(out.quotes().get(0).label()).isEqualTo("KOSPI");
        assertThat(out.quotes().get(0).value()).isEqualByComparingTo("2640.00");
        // (2640 - 2600) / 2600 = +1.54%
        assertThat(out.quotes().get(0).changePct()).isEqualByComparingTo("1.54");
        // 하락은 음수로 나온다
        assertThat(out.quotes().get(1).changePct()).isEqualByComparingTo("-0.71");
    }

    @Test
    @DisplayName("일부 심볼이 실패해도 나머지는 그대로 내보낸다")
    void skipsFailedSymbol() {
        YahooFinancePriceProvider provider = mock(YahooFinancePriceProvider.class);
        when(provider.getQuote("^KS11")).thenThrow(new RuntimeException("upstream 503"));
        when(provider.getQuote("KRW=X")).thenReturn(
                new MarketQuote("KRW=X", new BigDecimal("1400.00"), new BigDecimal("1400.00"), "KRW"));

        PublicQuoteListOutput out = serviceWith(
                new PublicQuoteProperties(true, 300, SYMBOLS), provider).quotes();

        // 실패한 심볼은 0 이나 옛 값으로 채우지 않고 목록에서 뺀다.
        assertThat(out.quotes()).hasSize(1);
        assertThat(out.quotes().get(0).symbol()).isEqualTo("KRW=X");
    }

    @Test
    @DisplayName("전일 종가를 모르면 변동률을 비운다")
    void omitsChangePctWithoutPreviousClose() {
        YahooFinancePriceProvider provider = mock(YahooFinancePriceProvider.class);
        when(provider.getQuote(anyString())).thenReturn(
                new MarketQuote("^KS11", new BigDecimal("2640.00"), null, "KRW"));

        PublicQuoteListOutput out = serviceWith(
                new PublicQuoteProperties(true, 300,
                        List.of(new PublicQuoteProperties.Symbol("^KS11", "KOSPI"))), provider).quotes();

        assertThat(out.quotes()).hasSize(1);
        assertThat(out.quotes().get(0).changePct()).isNull();
    }

    @Test
    @DisplayName("꺼져 있으면 외부 API를 부르지 않고 빈 목록을 준다")
    void returnsEmptyWhenDisabled() {
        YahooFinancePriceProvider provider = mock(YahooFinancePriceProvider.class);

        PublicQuoteListOutput out = serviceWith(
                new PublicQuoteProperties(false, 300, SYMBOLS), provider).quotes();

        assertThat(out.quotes()).isEmpty();
        verifyNoInteractions(provider);
    }

    @Test
    @DisplayName("설정에 없는 심볼은 조회하지 않는다")
    void queriesOnlyConfiguredSymbols() {
        YahooFinancePriceProvider provider = mock(YahooFinancePriceProvider.class);
        when(provider.getQuote("^KS11")).thenReturn(
                new MarketQuote("^KS11", new BigDecimal("2640.00"), new BigDecimal("2600.00"), "KRW"));

        serviceWith(new PublicQuoteProperties(true, 300,
                List.of(new PublicQuoteProperties.Symbol("^KS11", "KOSPI"))), provider).quotes();

        verify(provider).getQuote("^KS11");
        verify(provider, org.mockito.Mockito.never()).getQuote("AAPL");
    }
}
