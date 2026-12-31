package com.portket.app.batch.instrument;

import com.portket.app.batch.BatchProperties;
import com.portket.app.domain.InstrumentInbox;
import com.portket.app.repository.InstrumentInboxRepository;
import com.portket.app.repository.jooq.InstrumentCatalogJooqQuery;
import com.portket.app.service.InstrumentInboxMergeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersValidator;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.job.DefaultJobParametersValidator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.mapping.PassThroughLineMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDate;

/** 종목 수집, 적재, 병합을 차례로 실행한다. 적재 중에 실패하면 재시작 시 수집을 반복하지 않고 적재부터 이어간다. */
@Configuration
@RequiredArgsConstructor
public class InstrumentCatalogSyncJobConfig {

    public static final String JOB_NAME = "instrumentCatalogSyncJob";
    public static final String PARAM_MARKET = "market";
    public static final String PARAM_BIZ_DATE = "bizDate";

    private final JobRepository jobRepository;
    private final PlatformTransactionManager transactionManager;
    private final BatchProperties properties;
    private final InstrumentInboxRepository inboxRepository;
    private final InstrumentCatalogJooqQuery catalogQuery;
    private final InstrumentInboxMergeService mergeService;
    private final MeterRegistry meterRegistry;
    private final ObjectMapper objectMapper;

    @Bean
    public Job instrumentCatalogSyncJob(Step collectCatalogStep,
                                        Step loadCatalogStep,
                                        Step mergeCatalogStep) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .validator(instrumentCatalogJobParametersValidator())
                .start(collectCatalogStep)
                .next(loadCatalogStep)
                .next(mergeCatalogStep)
                .build();
    }

    /**
     * 파라미터 누락은 재실행으로 풀리지 않으므로 잡 시작 전에 막는다.
     * 두 값이 모두 식별 파라미터이므로 같은 (시장, 기준일) 재실행은 프레임워크가 거부한다.
     */
    @Bean
    public JobParametersValidator instrumentCatalogJobParametersValidator() {
        DefaultJobParametersValidator validator = new DefaultJobParametersValidator();
        validator.setRequiredKeys(new String[]{PARAM_MARKET, PARAM_BIZ_DATE});
        return validator;
    }

    @Bean
    public Step collectCatalogStep(Tasklet collectCatalogTasklet) {
        return new StepBuilder("collectCatalogStep", jobRepository)
                .tasklet(collectCatalogTasklet, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    public Tasklet collectCatalogTasklet(
            @Value("#{jobParameters['" + PARAM_MARKET + "']}") String market,
            @Value("#{jobParameters['" + PARAM_BIZ_DATE + "']}") String bizDate) {
        return new CollectCatalogTasklet(properties, market, bizDate);
    }

    @Bean
    public Step loadCatalogStep(FlatFileItemReader<String> catalogReader,
                                CatalogLineProcessor catalogLineProcessor,
                                InstrumentInboxWriter instrumentInboxWriter) {
        BatchProperties.InstrumentCatalog config = properties.getInstrumentCatalog();
        return new StepBuilder("loadCatalogStep", jobRepository)
                .<String, InstrumentInbox>chunk(config.getLoadChunkSize(), transactionManager)
                .reader(catalogReader)
                .processor(catalogLineProcessor)
                .writer(instrumentInboxWriter)
                .listener(instrumentInboxWriter)
                .faultTolerant()
                .skip(CatalogLineFormatException.class)
                .skipLimit(config.getLoadSkipLimit())
                .build();
    }

    @Bean
    @StepScope
    public FlatFileItemReader<String> catalogReader(
            @Value("#{jobParameters['" + PARAM_MARKET + "']}") String market,
            @Value("#{jobParameters['" + PARAM_BIZ_DATE + "']}") String bizDate) {
        return new FlatFileItemReaderBuilder<String>()
                .name("catalogReader")
                .resource(new FileSystemResource(
                        CatalogFilePath.resolve(properties.getWorkDir(), market, bizDate)))
                .lineMapper(new PassThroughLineMapper())
                // 재시작 시 읽던 줄 번호부터 이어가지 않고 파일을 처음부터 다시 읽는다.
                // 적재가 멱등(이미 있는 키는 건너뜀)이라 다시 읽어도 중복이 생기지 않는 반면,
                // 줄 번호 재개는 "산출 파일이 그때와 같다"를 전제한다. 수집 스텝이 다시 돌아
                // 파일이 재생성된 경우 그 전제가 깨져 앞부분을 통째로 건너뛴다.
                .saveState(false)
                .build();
    }

    @Bean
    @StepScope
    public CatalogLineProcessor catalogLineProcessor(
            @Value("#{jobParameters['" + PARAM_MARKET + "']}") String market,
            @Value("#{jobParameters['" + PARAM_BIZ_DATE + "']}") String bizDate) {
        return new CatalogLineProcessor(objectMapper, market, LocalDate.parse(bizDate));
    }

    @Bean
    @StepScope
    public InstrumentInboxWriter instrumentInboxWriter(
            @Value("#{jobParameters['" + PARAM_MARKET + "']}") String market,
            @Value("#{jobParameters['" + PARAM_BIZ_DATE + "']}") String bizDate) {
        return new InstrumentInboxWriter(inboxRepository, catalogQuery, market, LocalDate.parse(bizDate));
    }

    @Bean
    public Step mergeCatalogStep() {
        return new StepBuilder("mergeCatalogStep", jobRepository)
                .tasklet(new MergeInboxTasklet(mergeService, meterRegistry), transactionManager)
                .build();
    }
}
