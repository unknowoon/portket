package com.portket.app.batch.price;

import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.PriceService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class HourlyPriceUpdateRunnerTest {

    private static final List<String> CONTINUOUS_MARKETS = List.of("UPBIT", "FOREX");
    private final PriceService priceService = mock(PriceService.class);
    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(HourlyPriceUpdateRunner.class)
            .withBean(PriceService.class, () -> priceService)
            .withBean(MeterRegistry.class, () -> meterRegistry);

    private ApplicationContextRunner enabledRunner() {
        return contextRunner.withPropertyValues(
                "price.hourly-runner.enabled=true",
                "spring.main.web-application-type=none",
                "app.scheduling.enabled=false",
                "price.scheduler.enabled=false",
                "spring.batch.job.enabled=false");
    }

    @Test
    void normalStartupDoesNotRegisterOrRunHourlyJob() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(HourlyPriceUpdateRunner.class);
            verifyNoInteractions(priceService);
        });
    }

    @Test
    void enabledRunnerRequiresExplicitStandaloneMode() {
        contextRunner.withPropertyValues("price.hourly-runner.enabled=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseMessage(
                    "Hourly price runner requires spring.main.web-application-type=none");
            verifyNoInteractions(priceService);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "spring.main.web-application-type=servlet",
            "app.scheduling.enabled=true",
            "price.scheduler.enabled=true",
            "spring.batch.job.enabled=true"
    })
    void refusesStartupBeforeExecutingWithConflictingTriggers(String unsafeProperty) {
        enabledRunner().withPropertyValues(unsafeProperty).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);
            verifyNoInteractions(priceService);
        });
    }

    @Test
    void updatesOnlyContinuousMarketsOnceAndReturnsSuccess() {
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(result(3, 3));

        enabledRunner().run(context -> {
            assertThat(context).hasNotFailed();
            HourlyPriceUpdateRunner runner = context.getBean(HourlyPriceUpdateRunner.class);
            runner.run(new DefaultApplicationArguments());

            assertThat(runner.getExitCode()).isZero();
            verify(priceService).updatePricesByMarkets(CONTINUOUS_MARKETS);
            verifyNoMoreInteractions(priceService);
            assertThat(meterRegistry.counter("price.update.symbol", "result", "success", "group", "CONTINUOUS")
                    .count()).isEqualTo(3);
            assertThat(meterRegistry.timer("price.update.job", "job", "hourly").count()).isEqualTo(1);
        });
    }

    @Test
    void emptyMarketCatalogIsSuccessfulWithoutExpandingTheScope() {
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(result(0, 0));

        enabledRunner().run(context -> {
            HourlyPriceUpdateRunner runner = context.getBean(HourlyPriceUpdateRunner.class);
            runner.run(new DefaultApplicationArguments());

            assertThat(runner.getExitCode()).isZero();
            verify(priceService).updatePricesByMarkets(CONTINUOUS_MARKETS);
            verifyNoMoreInteractions(priceService);
        });
    }

    @Test
    void partialFailureReturnsNonzeroExitAndPreservesSymbolMetrics() {
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenReturn(result(3, 2));

        enabledRunner().run(context -> {
            HourlyPriceUpdateRunner runner = context.getBean(HourlyPriceUpdateRunner.class);
            runner.run(new DefaultApplicationArguments());

            assertThat(runner.getExitCode()).isEqualTo(1);
            assertThat(meterRegistry.counter("price.update.symbol", "result", "success", "group", "CONTINUOUS")
                    .count()).isEqualTo(2);
            assertThat(meterRegistry.counter("price.update.symbol", "result", "failure", "group", "CONTINUOUS")
                    .count()).isEqualTo(1);
        });
    }

    @Test
    void serviceExceptionReturnsNonzeroExitAndRecordsAbortedJob() {
        when(priceService.updatePricesByMarkets(CONTINUOUS_MARKETS)).thenThrow(new IllegalStateException("unavailable"));

        enabledRunner().run(context -> {
            HourlyPriceUpdateRunner runner = context.getBean(HourlyPriceUpdateRunner.class);
            runner.run(new DefaultApplicationArguments());

            assertThat(runner.getExitCode()).isEqualTo(1);
            assertThat(meterRegistry.counter("price.update.job.aborted", "job", "hourly").count()).isEqualTo(1);
            assertThat(meterRegistry.find("price.update.symbol").counters()).isEmpty();
            assertThat(meterRegistry.timer("price.update.job", "job", "hourly").count()).isEqualTo(1);
        });
    }

    private PriceUpdateResult result(int total, int success) {
        return PriceUpdateResult.builder()
                .totalCount(total)
                .successCount(success)
                .failedCount(total - success)
                .build();
    }
}
