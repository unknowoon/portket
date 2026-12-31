package com.portket.app.batch.price;

import com.portket.app.batch.BatchProperties;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.service.PriceService;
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

import java.util.List;

/**
 * 종가 반영 잡. 한국·미국 두 개로 나뉜다.
 *
 * <p>나눈 기준은 마감 시각이다. 두 시장은 마감이 9시간 이상 벌어져 있어 한 잡으로 묶으면
 * 어느 한쪽은 반드시 장중이거나 하루 지난 값이 된다. 잡을 나누면 각자 자기 시장이 닫힌
 * 직후에 돌고, 한쪽이 실패해도 다른 쪽 회차와 무관하게 그 시장만 재실행하면 된다.
 *
 * <p>기준일자는 각 시장의 현지 거래일이다. 한국 잡은 KST 날짜, 미국 잡은 뉴욕 날짜를 받는다 —
 * 미국 마감은 한국 시간으로 다음 날 새벽이라 KST 날짜를 쓰면 하루 밀린 라벨이 붙는다.
 *
 * <p>기준일자는 잡 멱등 키이면서 제공자에게 요청할 실제 거래일이다. 재시작 시에도
 * 그날 일봉을 조회하며 현재 시세를 다른 날짜의 종가로 붙이지 않는다.
 */
@Configuration
@RequiredArgsConstructor
public class ClosingPriceUpdateJobConfig {

    public static final String KR_JOB_NAME = "krClosingPriceUpdateJob";
    public static final String US_JOB_NAME = "usClosingPriceUpdateJob";
    public static final String PARAM_BIZ_DATE = "bizDate";

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final PriceService priceService;
    private final InstrumentRepository instrumentRepository;
    private final MeterRegistry meterRegistry;
    private final BatchProperties properties;

    @Bean
    public Job krClosingPriceUpdateJob(Step krClosingPriceStep) {
        return new JobBuilder(KR_JOB_NAME, jobRepository)
                .validator(closingPriceJobParametersValidator())
                .start(krClosingPriceStep)
                .build();
    }

    @Bean
    public Job usClosingPriceUpdateJob(Step usClosingPriceStep) {
        return new JobBuilder(US_JOB_NAME, jobRepository)
                .validator(closingPriceJobParametersValidator())
                .start(usClosingPriceStep)
                .build();
    }

    @Bean
    public JobParametersValidator closingPriceJobParametersValidator() {
        DefaultJobParametersValidator validator = new DefaultJobParametersValidator();
        validator.setRequiredKeys(new String[]{PARAM_BIZ_DATE});
        return validator;
    }

    @Bean
    public Step krClosingPriceStep() {
        return step("krClosingPriceStep", "KR", properties.getClosingPrice().getKr().getMarkets());
    }

    @Bean
    public Step usClosingPriceStep() {
        return step("usClosingPriceStep", "US", properties.getClosingPrice().getUs().getMarkets());
    }

    private Step step(String stepName, String groupLabel, List<String> markets) {
        ClosingPriceUpdateTasklet tasklet = new ClosingPriceUpdateTasklet(
                priceService,
                instrumentRepository,
                meterRegistry,
                markets,
                properties.getClosingPrice().getPageSize(),
                groupLabel);
        return new StepBuilder(stepName, jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }
}
