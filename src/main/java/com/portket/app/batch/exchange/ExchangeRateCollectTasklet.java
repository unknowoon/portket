package com.portket.app.batch.exchange;

import com.portket.app.service.ExchangeRateService;
import java.time.LocalDate;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;

/**
 * 기준일자 통화쌍 환율을 저장하는 스텝.
 *
 * <p>통화쌍 단위 실패는 허용한다(일부가 실패해도 나머지는 저장된다). 다만 전량 실패는
 * 스텝 실패로 본다 — 그날 환산이 통째로 막힌 상태를 성공으로 남기면 지표만 보고는
 * 알 수 없다.
 */
@Slf4j
@RequiredArgsConstructor
public class ExchangeRateCollectTasklet implements Tasklet {

    private final ExchangeRateService exchangeRateService;
    private final MeterRegistry meterRegistry;

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            String parameter = contribution.getStepExecution().getJobParameters()
                    .getString(ExchangeRateCollectJobConfig.PARAM_BIZ_DATE);
            ExchangeRateService.Result result = exchangeRateService.collectDaily(LocalDate.parse(parameter));
            log.info("Exchange rate collection completed: {}/{} saved (failed={})",
                    result.saved(), result.total(), result.failed());

            meterRegistry.counter("exchange.rate.collection", "result", "success")
                    .increment(result.saved());
            meterRegistry.counter("exchange.rate.collection", "result", "failure")
                    .increment(result.failed().size());
            contribution.incrementWriteCount(result.saved());

            if (result.total() > 0 && result.saved() == 0) {
                throw new IllegalStateException(
                        "환율 전량 수집 실패 — total=%d failed=%s".formatted(result.total(), result.failed()));
            }
            return RepeatStatus.FINISHED;
        } finally {
            sample.stop(Timer.builder("exchange.rate.job")
                    .description("Daily exchange rate collection duration")
                    .register(meterRegistry));
        }
    }
}
