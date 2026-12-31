package com.portket.integration;

import com.portket.app.batch.BatchProperties;
import com.portket.app.batch.instrument.CatalogFilePath;
import com.portket.app.batch.instrument.InstrumentCatalogSyncJobConfig;
import com.portket.app.domain.InstrumentInbox;
import com.portket.app.repository.InstrumentInboxRepository;
import com.portket.app.repository.InstrumentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.test.JobRepositoryTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 종목 카탈로그 동기화 잡 통합 테스트 — 수집 → 적재 → 머지 3스텝을 실제 PostgreSQL 위에서 돌린다.
 *
 * <p>수집기 자리에는 고정 출력을 내는 스크립트를 세운다. 외부 네트워크를 타지 않으면서
 * 스텝 사이의 연결(앞 스텝 산출 파일을 뒤 스텝이 찾는지, 실패가 뒤 스텝을 막는지,
 * 재시작이 성공한 앞 스텝을 건너뛰는지)을 검증하는 것이 목적이다.
 *
 * <p>배치는 자체 트랜잭션으로 커밋하므로 이 테스트에는 {@code @Transactional} 을 두지 않는다.
 * 대신 회차마다 고유한 단축코드를 쓰고 뒷정리를 직접 한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("종목 카탈로그 동기화 잡 통합 테스트")
class InstrumentCatalogSyncJobIntegrationTest {

    /** 수집 파라미터 겸 대기 테이블의 출처. 잡 파라미터·작업 파일 경로가 이 값을 쓴다. */
    private static final String MARKET = "KRX";

    /**
     * 머지 결과로 종목 마스터에 남는 시장. 아래 고정 수집 데이터의 {@code raw.Market} 값이다.
     *
     * <p>출처와 다르다. 출처는 수집 파라미터라 {@code "KRX"} 로 뭉뚱그려져 있고, 그 값으로는
     * 가격 조회용 종목 기호에 거래소 접미사를 붙일 수 없다. 머지는 원본의 세밀한 값을 쓴다.
     */
    private static final String MERGED_MARKET = "KOSPI";

    /** 잡 인스턴스를 회차마다 새로 만들기 위한 식별용 파라미터. 잡 자체는 읽지 않는다. */
    private static final String PARAM_TEST_RUN_ID = "testRunId";

    @Autowired private JobLauncher jobLauncher;
    @Autowired private Job instrumentCatalogSyncJob;
    @Autowired private BatchProperties properties;
    @Autowired private InstrumentInboxRepository inboxRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private JobRepository jobRepository;

    private JobRepositoryTestUtils jobRepositoryTestUtils;
    private final List<JobExecution> executions = new ArrayList<>();
    private String tickerA;
    private String tickerB;
    private String bizDate;
    private String testRunId;
    private Path collectorScript;

    @BeforeEach
    void setUp() {
        jobRepositoryTestUtils = new JobRepositoryTestUtils(jobRepository);
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        tickerA = "A" + suffix;
        tickerB = "B" + suffix;
        // 회차마다 다른 기준일을 써서 다른 테스트가 만든 대기 행·작업 파일과 섞이지 않게 한다.
        bizDate = LocalDate.of(2000, 1, 1).plusDays(Math.abs(suffix.hashCode() % 9000)).toString();
        testRunId = UUID.randomUUID().toString();
    }

    @AfterEach
    void tearDown() throws IOException {
        inboxRepository.findTickersBySourceAndBizDate(MARKET, LocalDate.parse(bizDate));
        inboxRepository.findBySourceAndBizDateAndTicker(MARKET, LocalDate.parse(bizDate), tickerA)
                .ifPresent(inboxRepository::delete);
        inboxRepository.findBySourceAndBizDateAndTicker(MARKET, LocalDate.parse(bizDate), tickerB)
                .ifPresent(inboxRepository::delete);
        instrumentRepository.findByMarketAndTicker(MERGED_MARKET, tickerA).ifPresent(instrumentRepository::delete);
        instrumentRepository.findByMarketAndTicker(MERGED_MARKET, tickerB).ifPresent(instrumentRepository::delete);

        Path output = CatalogFilePath.resolve(properties.getWorkDir(), MARKET, bizDate);
        Files.deleteIfExists(output);
        if (collectorScript != null) {
            Files.deleteIfExists(collectorScript);
        }

        jobRepositoryTestUtils.removeJobExecutions(executions);
    }

    @Test
    @DisplayName("수집·적재·머지가 순서대로 돌아 대기 테이블과 종목 마스터에 각각 반영된다")
    void 세_스텝이_순서대로_반영된다() throws Exception {
        // Arrange
        givenCollectorEmitting(twoValidLines());

        // Act
        JobExecution execution = launch();

        // Assert
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(stepNames(execution))
                .containsExactly("collectCatalogStep", "loadCatalogStep", "mergeCatalogStep");

        assertThat(inboxRepository.findBySourceAndBizDateAndTicker(MARKET, LocalDate.parse(bizDate), tickerA))
                .isPresent();
        assertThat(instrumentRepository.findByMarketAndTicker(MERGED_MARKET, tickerA)).isPresent();
        assertThat(instrumentRepository.findByMarketAndTicker(MERGED_MARKET, tickerB)).isPresent();

        // 머지된 행은 표식이 채워져 다음 회차에 다시 잡히지 않는다.
        InstrumentInbox merged = inboxRepository
                .findBySourceAndBizDateAndTicker(MARKET, LocalDate.parse(bizDate), tickerA).orElseThrow();
        assertThat(merged.getMergedAt()).isNotNull();
    }

    @Test
    @DisplayName("형식이 깨진 줄은 건너뛰고 정상 줄만 적재된다")
    void 깨진_줄은_건너뛴다() throws Exception {
        givenCollectorEmitting(List.of(
                validLine(tickerA, "정상종목"),
                "이건 JSON 이 아니다",
                validLine(tickerB, "다른종목")));

        JobExecution execution = launch();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        StepExecution load = stepExecution(execution, "loadCatalogStep");
        assertThat(load.getSkipCount()).isEqualTo(1);
        assertThat(load.getWriteCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("수집이 실패하면 적재·머지는 실행되지 않는다")
    void 수집_실패는_뒤_스텝을_막는다() throws Exception {
        givenCollectorScript("""
                #!/bin/sh
                exit 1
                """);

        JobExecution execution = launch();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(stepNames(execution)).containsExactly("collectCatalogStep");
        assertThat(inboxRepository.findBySourceAndBizDateAndTicker(MARKET, LocalDate.parse(bizDate), tickerA))
                .isEmpty();
    }

    @Test
    @DisplayName("수집 결과가 0건이면 실패한다 — 정상 종료한 빈 수집을 성공으로 넘기지 않는다")
    void 빈_수집은_실패한다() throws Exception {
        givenCollectorScript("""
                #!/bin/sh
                exit 0
                """);

        JobExecution execution = launch();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    }

    @Test
    @DisplayName("적재가 실패한 회차를 재시작하면 수집은 건너뛰고 적재부터 다시 시작한다")
    void 재시작은_성공한_앞_스텝을_건너뛴다() throws Exception {
        // Arrange — 수집은 성공하되 전량 형식 오류라 적재가 0건으로 실패하는 상황.
        givenCollectorEmitting(List.of("깨진 줄 하나"));

        JobExecution failed = launch();
        assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(stepNames(failed)).containsExactly("collectCatalogStep", "loadCatalogStep");

        // 산출 파일을 정상 내용으로 바꾸고, 수집기는 호출되면 실패하도록 세워둔다.
        // 재시작이 수집을 건너뛰지 않으면 이 스크립트가 불려 잡이 다시 실패한다.
        Files.write(CatalogFilePath.resolve(properties.getWorkDir(), MARKET, bizDate), twoValidLines());
        givenCollectorScript("""
                #!/bin/sh
                exit 1
                """);

        // Act — 같은 파라미터로 재시작.
        JobExecution restarted = launch();

        // Assert
        assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(stepNames(restarted)).containsExactly("loadCatalogStep", "mergeCatalogStep");
        assertThat(instrumentRepository.findByMarketAndTicker(MERGED_MARKET, tickerA)).isPresent();
        assertThat(instrumentRepository.findByMarketAndTicker(MERGED_MARKET, tickerB)).isPresent();
    }

    private JobExecution launch() throws Exception {
        JobParameters params = new JobParametersBuilder()
                .addString(InstrumentCatalogSyncJobConfig.PARAM_MARKET, MARKET)
                .addString(InstrumentCatalogSyncJobConfig.PARAM_BIZ_DATE, bizDate)
                // 잡이 읽지 않는 식별용 파라미터. 재시작 검증은 같은 값으로 다시 부르므로
                // 같은 인스턴스를 이어받는다. 잡 파라미터 검증기는 필수 키만 지정해 두어
                // 추가 키를 거부하지 않는다(InstrumentCatalogSyncJobConfig:75-78).
                .addString(PARAM_TEST_RUN_ID, testRunId)
                .toJobParameters();
        JobExecution execution = jobLauncher.run(instrumentCatalogSyncJob, params);
        executions.add(execution);
        return execution;
    }

    private List<String> twoValidLines() {
        return List.of(validLine(tickerA, "종목가"), validLine(tickerB, "종목나"));
    }

    private String validLine(String ticker, String name) {
        return """
                {"source":"%s","biz_date":"%s","ticker":"%s","name":"%s","currency":"KRW",\
                "isin":null,"raw":{"Market":"KOSPI"}}"""
                .formatted(MARKET, bizDate, ticker, name);
    }

    /** 수집기 자리에 고정 출력을 내는 스크립트를 세운다. */
    private void givenCollectorEmitting(List<String> lines) throws IOException {
        StringBuilder script = new StringBuilder("#!/bin/sh\n");
        for (String line : lines) {
            script.append("cat <<'CHIC_EOF'\n").append(line).append("\nCHIC_EOF\n");
        }
        script.append("exit 0\n");
        givenCollectorScript(script.toString());
    }

    private void givenCollectorScript(String script) throws IOException {
        if (collectorScript == null) {
            collectorScript = Files.createTempFile("fake-collector", ".sh");
        }
        Files.writeString(collectorScript, script);
        Files.setPosixFilePermissions(collectorScript, PosixFilePermissions.fromString("rwxr-xr-x"));
        properties.getInstrumentCatalog().setCollectorCommand(collectorScript.toString());
    }

    private static List<String> stepNames(JobExecution execution) {
        return execution.getStepExecutions().stream()
                .sorted((a, b) -> Long.compare(a.getId(), b.getId()))
                .map(StepExecution::getStepName)
                .toList();
    }

    private static StepExecution stepExecution(JobExecution execution, String stepName) {
        return execution.getStepExecutions().stream()
                .filter(step -> step.getStepName().equals(stepName))
                .findFirst()
                .orElseThrow(() -> new AssertionError("스텝을 찾을 수 없다: " + stepName));
    }
}
