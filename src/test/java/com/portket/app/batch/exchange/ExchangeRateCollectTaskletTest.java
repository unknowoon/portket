package com.portket.app.batch.exchange;

import com.portket.app.service.ExchangeRateService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.ExecutionContext;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/** 일부 통화쌍만 실패하면 수집에 성공한 환율을 보존하고, 모든 통화쌍이 실패하면 스텝을 실패로 처리한다. */
@ExtendWith(MockitoExtension.class)
@DisplayName("환율 수집 배치 스텝")
class ExchangeRateCollectTaskletTest {

    private static final java.time.LocalDate BIZ_DATE = java.time.LocalDate.of(2026, 12, 2);

    @Mock
    private ExchangeRateService exchangeRateService;

    private MeterRegistry meterRegistry;
    private ExchangeRateCollectTasklet tasklet;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        tasklet = new ExchangeRateCollectTasklet(exchangeRateService, meterRegistry);
    }

    @Test
    @DisplayName("일부 통화쌍이 실패해도 스텝은 성공하고 성공·실패 건수가 지표에 나뉘어 기록된다")
    void 부분_실패는_허용되고_지표에_나뉘어_기록된다() throws Exception {
        // Arrange
        when(exchangeRateService.collectDaily(BIZ_DATE))
                .thenReturn(new ExchangeRateService.Result(5, 4, List.of("EUR")));
        StepContribution contribution = newContribution();

        // Act
        tasklet.execute(contribution, null);

        // Assert
        assertThat(meterRegistry.counter("exchange.rate.collection", "result", "success").count())
                .isEqualTo(4.0);
        assertThat(meterRegistry.counter("exchange.rate.collection", "result", "failure").count())
                .isEqualTo(1.0);
        assertThat(meterRegistry.timer("exchange.rate.job").count()).isEqualTo(1L);
        assertThat(contribution.getWriteCount()).isEqualTo(4);
    }

    @Test
    @DisplayName("전량 실패는 스텝을 실패시킨다 — 그날 환산이 통째로 막힌 상태를 성공으로 남기지 않는다")
    void 전량_실패는_스텝을_실패시킨다() {
        when(exchangeRateService.collectDaily(BIZ_DATE))
                .thenReturn(new ExchangeRateService.Result(3, 0, List.of("USD", "EUR", "JPY")));

        assertThatThrownBy(() -> tasklet.execute(newContribution(), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("환율 전량 수집 실패");

        // 실패해도 소요 시간은 기록되어야 관측이 끊기지 않는다.
        assertThat(meterRegistry.timer("exchange.rate.job").count()).isEqualTo(1L);
    }

    @Test
    @DisplayName("수집 대상이 없으면(공급자 비활성) 실패로 보지 않는다")
    void 수집_대상이_없으면_성공이다() throws Exception {
        when(exchangeRateService.collectDaily(BIZ_DATE))
                .thenReturn(new ExchangeRateService.Result(0, 0, List.of()));

        tasklet.execute(newContribution(), null);

        assertThat(meterRegistry.counter("exchange.rate.collection", "result", "failure").count())
                .isEqualTo(0.0);
    }

    private static StepContribution newContribution() {
        StepExecution stepExecution = new StepExecution("collectExchangeRateStep", new JobExecution(1L,
                new org.springframework.batch.core.JobParametersBuilder()
                        .addString("bizDate", BIZ_DATE.toString()).toJobParameters()));
        stepExecution.setExecutionContext(new ExecutionContext());
        return new StepContribution(stepExecution);
    }
}
