package com.portket.integration;

import com.portket.app.batch.price.HourlyPriceUpdateRunner;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.PriceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.batch.JobLauncherApplicationRunner;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 실제 non-web 부팅에서도 이 갱신만 한 번 실행되고 다른 트리거가 빠지는지 검증한다. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "price.hourly-runner.enabled=true",
                "spring.main.web-application-type=none",
                "app.scheduling.enabled=false",
                "price.scheduler.enabled=false",
                "spring.batch.job.enabled=false"
        }
)
@ActiveProfiles("test")
class HourlyPriceUpdateRunnerIntegrationTest {

    @Autowired private ApplicationContext context;
    @Autowired private HourlyPriceUpdateRunner runner;
    @Autowired private PriceService priceService;

    @Test
    void standaloneBootRunsOnlyTheRequestedHourlyUpdate() {
        assertThat(runner.getExitCode()).isZero();
        verify(priceService).updatePricesByMarkets(List.of("UPBIT", "FOREX"));
        verifyNoMoreInteractions(priceService);
        assertThat(context.getBeansOfType(JobLauncherApplicationRunner.class)).isEmpty();
        assertThat(context.containsBean("schedulingConfig")).isFalse();
        assertThat(context.containsBean("batchJobScheduler")).isFalse();
        assertThat(context.containsBean("priceUpdateScheduler")).isFalse();
    }

    @TestConfiguration
    static class PriceServiceFixture {

        @Bean
        @Primary
        PriceService hourlyPriceServiceFixture() {
            PriceService service = mock(PriceService.class);
            when(service.updatePricesByMarkets(List.of("UPBIT", "FOREX")))
                    .thenReturn(PriceUpdateResult.builder().totalCount(2).successCount(2).failedCount(0).build());
            return service;
        }
    }
}
