package com.portket.app.batch.exchange;

import com.portket.app.service.ExchangeRateService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersValidator;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.DefaultJobParametersValidator;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 환율 일별 수집 잡. 기준일자 통화쌍 환율을 저장한다.
 *
 * <p>수집 로직은 기존 서비스를 그대로 호출한다. 통화쌍 단위 실패는 허용하되
 * 전량 실패는 스텝 실패로 본다 — 그날 환산이 통째로 막히는 상태를 성공으로 남기지 않는다.
 *
 * <p>종목 카탈로그 동기화와 순서 의존이 없다. 별도 잡으로 둔다.
 */
@Configuration
@RequiredArgsConstructor
public class ExchangeRateCollectJobConfig {

    public static final String JOB_NAME = "exchangeRateCollectJob";
    public static final String PARAM_BIZ_DATE = "bizDate";

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final ExchangeRateService exchangeRateService;
    private final MeterRegistry meterRegistry;

    @Bean
    public Job exchangeRateCollectJob(Step collectExchangeRateStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .validator(exchangeRateJobParametersValidator())
                .start(collectExchangeRateStep)
                .build();
    }

    @Bean
    public JobParametersValidator exchangeRateJobParametersValidator() {
        DefaultJobParametersValidator validator = new DefaultJobParametersValidator();
        validator.setRequiredKeys(new String[]{PARAM_BIZ_DATE});
        return validator;
    }

    @Bean
    public Step collectExchangeRateStep() {
        return new StepBuilder("collectExchangeRateStep", jobRepository)
                .tasklet(new ExchangeRateCollectTasklet(exchangeRateService, meterRegistry), transactionManager)
                .build();
    }
}
