package com.portket.app.scheduler;

import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.PriceService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * (부분 실패 허용) + 메트릭 정합성 회귀 방지.
 * 스케줄러 메트릭의 카운터·Timer 가 실제로 호출되는지 검증.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("가격 업데이트 스케줄러 메트릭 계측")
class PriceUpdateSchedulerTest {

    /** 스케줄러가 넘기는 시장 목록. 프로덕션 상수와 같은 값을 여기에 박아 변경이 드러나게 한다. */
    private static final List<String> CONTINUOUS_MARKETS = List.of("UPBIT", "FOREX");

    @Mock
    private PriceService priceService;

    private MeterRegistry meterRegistry;
    private PriceUpdateScheduler scheduler;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        scheduler = new PriceUpdateScheduler(priceService, meterRegistry);
        scheduler.initMetrics();
        // 잡별 토글은 @Value 주입이라 단위 테스트에서는 기본값(false)으로 남는다.
        // 메트릭 검증이 목적인 이 클래스에서는 전부 켠 상태를 전제로 한다.
        setToggles(true, true);
    }

    private void setToggles(boolean hourly, boolean development) {
        ReflectionTestUtils.setField(scheduler, "hourlyEnabled", hourly);
        ReflectionTestUtils.setField(scheduler, "developmentEnabled", development);
    }

    @Test
    @DisplayName("부분 실패 시 - success/failure 카운터 분리 증분")
    void runPriceJob_partialFailure_countersIncrementSeparately() {
        // 3개 중 2개 성공, 1개 실패
        PriceUpdateResult partial = PriceUpdateResult.builder()
                .totalCount(3)
                .successCount(2)
                .failedSymbols(List.of("UNKNOWN_SYMBOL"))
                .build();
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(partial);

        scheduler.updatePricesHourly();

        assertThat(meterRegistry.counter("price.update.symbol", "result", "success", "group", "CONTINUOUS").count())
                .isEqualTo(2.0);
        assertThat(meterRegistry.counter("price.update.symbol", "result", "failure", "group", "CONTINUOUS").count())
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("전체 성공 시 - failure 카운터는 0")
    void runPriceJob_allSuccess_failureCounterZero() {
        PriceUpdateResult allOk = PriceUpdateResult.builder()
                .totalCount(5)
                .successCount(5)
                .failedSymbols(List.of())
                .build();
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(allOk);

        scheduler.updatePricesHourly();

        assertThat(meterRegistry.counter("price.update.symbol", "result", "success", "group", "CONTINUOUS").count())
                .isEqualTo(5.0);
        assertThat(meterRegistry.counter("price.update.symbol", "result", "failure", "group", "CONTINUOUS").count())
                .isEqualTo(0.0);
    }

    @Test
    @DisplayName("priceService 예외 시 - job.aborted 카운터로만 기록 (symbol 카운터 분모 왜곡 방지)")
    void runPriceJob_serviceThrows_recordsJobAbortedAndDoesNotPropagate() {
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenThrow(new RuntimeException("boom"));

        // 예외 던지지 않고 정상 종료해야 다음 스케줄 주기가 살아있음
        scheduler.updatePricesHourly();

        assertThat(meterRegistry.counter("price.update.symbol", "result", "failure", "group", "CONTINUOUS").count())
                .as("잡 전체 예외는 심볼 실패 카운터를 왜곡시키면 안 됨")
                .isEqualTo(0.0);
        assertThat(meterRegistry.counter("price.update.symbol", "result", "success", "group", "CONTINUOUS").count())
                .isEqualTo(0.0);
        // 대신 잡 단위 abort 카운터가 증분되어 alerting 분리 가능
        assertThat(meterRegistry.counter("price.update.job.aborted", "job", "hourly").count())
                .as("잡 abort 는 별도 카운터로 계측되어야 함")
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("job 태그로 hourly/development 잡 단위 latency 분리 기록")
    void runPriceJob_jobTagDistinguishesScheduler() {
        PriceUpdateResult ok = PriceUpdateResult.builder()
                .totalCount(1).successCount(1).failedSymbols(List.of()).build();
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(ok);

        scheduler.updatePricesHourly();
        scheduler.updatePricesForDevelopment();

        assertThat(meterRegistry.timer("price.update.job", "job", "hourly").count()).isEqualTo(1L);
        assertThat(meterRegistry.timer("price.update.job", "job", "development").count()).isEqualTo(1L);
    }


    @Test
    @DisplayName("개발용 갱신이 꺼져 있으면 - 가격 서비스를 호출하지 않는다")
    void development_disabled_doesNotCallPriceService() {
        setToggles(true, false);

        scheduler.updatePricesForDevelopment();

        verifyNoInteractions(priceService);
    }

    @Test
    @DisplayName("주기 갱신 대상은 크립토·환율뿐 - 주식 시장은 넘기지 않는다")
    void 주기_갱신은_주식을_대상에_넣지_않는다() {
        // 주식 종가는 시장별 배치가 처리하므로 시간별 갱신은 가상자산과 환율로 한정한다.
        PriceUpdateResult ok = PriceUpdateResult.builder()
                .totalCount(1).successCount(1).failedSymbols(List.of()).build();
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(ok);

        scheduler.updatePricesHourly();

        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(priceService).updatePricesByMarkets(captor.capture());
        assertThat(captor.getValue())
                .containsExactlyInAnyOrder("UPBIT", "FOREX")
                .doesNotContain("KOSPI", "KOSDAQ", "NASDAQ", "NYSE", "AMEX");
    }

    @Test
    @DisplayName("매시 갱신이 꺼져 있으면 - 가격 서비스를 호출하지 않는다")
    void hourly_disabled_doesNotCallPriceService() {
        setToggles(false, true);

        scheduler.updatePricesHourly();

        verifyNoInteractions(priceService);
    }

    // 일별 환율 수집 지표는 ExchangeRateCollectTaskletTest에서 검증한다.
}
