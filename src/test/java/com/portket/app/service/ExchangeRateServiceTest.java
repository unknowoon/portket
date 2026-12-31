package com.portket.app.service;

import com.portket.app.domain.ExchangeRate;
import com.portket.app.repository.ExchangeRateRepository;
import com.portket.app.service.provider.ExchangeRatePriceProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@DisplayName("ExchangeRateService 단위 테스트")
class ExchangeRateServiceTest {

    private ExchangeRatePriceProvider provider;
    private ExchangeRateRepository repository;
    private ExchangeRateService service;

    @BeforeEach
    void setUp() {
        provider = mock(ExchangeRatePriceProvider.class);
        repository = mock(ExchangeRateRepository.class);
        service = new ExchangeRateService(provider, repository);
    }

    @Test
    @DisplayName("provider disabled - 아무것도 하지 않고 saved=0")
    void skipsWhenDisabled() {
        when(provider.isEnabled()).thenReturn(false);

        ExchangeRateService.Result r = service.collectDaily();

        assertThat(r.saved()).isZero();
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("provider 가 반환한 pair 수만큼 UPSERT, 오늘자 존재하면 updateClose")
    void upsertsEachPair() {
        when(provider.isEnabled()).thenReturn(true);
        // 일부 pair 만 반환하도록 mock (전체가 아니라도 정상)
        when(provider.getPrices(anyList())).thenReturn(Map.of(
                "USDKRW", new BigDecimal("1300.00"),
                "USDJPY", new BigDecimal("150.0")
        ));
        when(repository.findByCurrencyPairAndRateDate(anyString(), any(LocalDate.class)))
                .thenReturn(Optional.empty());
        when(repository.save(any(ExchangeRate.class))).thenAnswer(inv -> inv.getArgument(0));

        ExchangeRateService.Result r = service.collectDaily();

        ArgumentCaptor<ExchangeRate> captor = ArgumentCaptor.forClass(ExchangeRate.class);
        verify(repository, times(2)).save(captor.capture());
        List<ExchangeRate> saved = captor.getAllValues();
        assertThat(saved).extracting(ExchangeRate::getCurrencyPair)
                .containsExactlyInAnyOrder("USDKRW", "USDJPY");
        assertThat(r.saved()).isEqualTo(2);
    }

    @Test
    @DisplayName("오늘자 row 존재하면 close 만 덮어쓰는 updateClose 호출")
    void updatesExistingRow() {
        when(provider.isEnabled()).thenReturn(true);
        when(provider.getPrices(anyList())).thenReturn(Map.of("USDKRW", new BigDecimal("1310.00")));

        ExchangeRate existing = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1300.00"))
                .build();
        when(repository.findByCurrencyPairAndRateDate("USDKRW", LocalDate.now()))
                .thenReturn(Optional.of(existing));
        when(repository.save(any(ExchangeRate.class))).thenAnswer(inv -> inv.getArgument(0));

        service.collectDaily();

        assertThat(existing.getClose()).isEqualByComparingTo("1310.00");
    }

    @Test
    @DisplayName("provider 가 예외 던지면 saved=0, failed=pairs 전체")
    void providerFailureReturnsFailed() {
        when(provider.isEnabled()).thenReturn(true);
        when(provider.getPrices(anyList())).thenThrow(new RuntimeException("network"));

        ExchangeRateService.Result r = service.collectDaily();

        assertThat(r.saved()).isZero();
        assertThat(r.failed()).isNotEmpty();
        verify(repository, never()).save(any());
    }

    @Test
    void 지난_기준일에_최신_환율을_쓰기_전에_중단한다() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                service.collectDaily(java.time.LocalDate.of(2000, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(repository, never()).save(any());
    }
}
