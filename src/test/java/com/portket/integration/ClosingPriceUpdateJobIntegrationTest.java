package com.portket.integration;

import com.portket.app.batch.price.ClosingPriceUpdateJobConfig;
import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.Region;
import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.service.PriceService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.test.JobRepositoryTestUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 종가 반영 잡 통합 테스트 — 한국·미국 두 잡이 각자 자기 시장만 집어 오는지를 실제 DB 위에서 본다.
 *
 * <p>가격 조회는 대역으로 세운다. 외부 시세 제공자를 타지 않으면서, 잡이 어떤 종목을 대상으로
 * 넘기는지(시장 범위·페이징 이어받기)를 검증하는 것이 목적이다. 값을 실제로 받아 쓰는 부분은
 * 서비스 단위 테스트가 맡는다.
 *
 * <p>배치는 자체 트랜잭션으로 커밋하므로 {@code @Transactional} 을 두지 않고 뒷정리를 직접 한다.
 * 기준일자는 회차마다 다른 값을 쓰고 잡 실행 이력도 지운다. 고정값을 쓰면 첫 빌드에서만
 * 통과하고 그 다음부터는 "이미 완료된 기준일자" 로 막혀 실행조차 되지 않는다.
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("종가 반영 잡 통합 테스트")
class ClosingPriceUpdateJobIntegrationTest {

    @Autowired private JobLauncher jobLauncher;
    @Autowired private Job krClosingPriceUpdateJob;
    @Autowired private Job usClosingPriceUpdateJob;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private JobRepository jobRepository;

    @MockBean private PriceService priceService;

    private JobRepositoryTestUtils jobRepositoryTestUtils;
    private final List<JobExecution> executions = new ArrayList<>();
    private final List<Long> createdIds = new ArrayList<>();
    private String suffix;
    /** 회차 고유 기준일자의 기준점. 회차마다 10일 간격을 띄워 다른 회차와 겹치지 않게 한다. */
    private long bizDateBase;
    private Long kospiId;
    private Long kosdaqGlobalId;
    private Long konexId;
    private Long nasdaqId;

    @BeforeEach
    void setUp() {
        jobRepositoryTestUtils = new JobRepositoryTestUtils(jobRepository);
        suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        bizDateBase = Math.floorMod(suffix.hashCode(), 3000) * 10L;
        kospiId = save("KOSPI", "K1" + suffix, Currency.KRW, Region.KR, "KR");
        kosdaqGlobalId = save("KOSDAQ GLOBAL", "K2" + suffix, Currency.KRW, Region.KR, "KR");
        konexId = save("KONEX", "K3" + suffix, Currency.KRW, Region.KR, "KR");
        nasdaqId = save("NASDAQ", "U1" + suffix, Currency.USD, Region.US, "US");

        // 대역은 넘어온 만큼 전부 성공했다고 답한다 — 전량 실패 판정에 걸리지 않게.
        when(priceService.updateClosingPrices(anyList(), any(LocalDate.class)))
                .thenAnswer(inv -> {
                    List<?> ids = inv.getArgument(0);
                    return PriceUpdateResult.builder()
                            .totalCount(ids.size())
                            .successCount(ids.size())
                            .failedSymbols(List.of())
                            .build();
                });
    }

    @AfterEach
    void tearDown() {
        instrumentRepository.deleteAllById(createdIds);
        jobRepositoryTestUtils.removeJobExecutions(executions);
    }

    @Test
    @DisplayName("한국 잡은 코스피·코스닥글로벌을 대상에 넣고 미국 종목은 건드리지 않는다")
    void 한국잡은_한국시장만() throws Exception {
        JobExecution execution = launch(krClosingPriceUpdateJob, bizDate(0));

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        List<Long> passed = capturedIds();
        assertThat(passed).contains(kospiId, kosdaqGlobalId);
        assertThat(passed).doesNotContain(nasdaqId);
        verify(priceService, atLeastOnce()).updateClosingPrices(anyList(), eq(LocalDate.parse(bizDate(0))));
    }

    @Test
    @DisplayName("한국 잡도 코넥스는 대상에서 뺀다 — 가격 출처가 그 종목을 정확히 주지 못한다")
    void 코넥스는_대상에서_제외() throws Exception {
        // 넣어 두면 매 회차 실패로만 집계돼 성공률이 사실과 다르게 읽힌다.
        launch(krClosingPriceUpdateJob, bizDate(1));

        assertThat(capturedIds()).doesNotContain(konexId);
    }

    @Test
    @DisplayName("미국 잡은 나스닥을 대상에 넣고 한국 종목은 건드리지 않는다")
    void 미국잡은_미국시장만() throws Exception {
        JobExecution execution = launch(usClosingPriceUpdateJob, bizDate(2));

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        List<Long> passed = capturedIds();
        assertThat(passed).contains(nasdaqId);
        assertThat(passed).doesNotContain(kospiId, kosdaqGlobalId, konexId);
    }

    @Test
    @DisplayName("기준일자 없이는 실행되지 않는다")
    void 기준일자_필수() {
        assertThatThrownBy(() -> jobLauncher.run(krClosingPriceUpdateJob, new JobParameters()))
                .isInstanceOf(JobParametersInvalidException.class);
    }

    @Test
    @DisplayName("같은 기준일자로 두 번째 실행은 프레임워크가 막는다 — 하루 한 번 보장")
    void 같은_기준일_재실행_거부() throws Exception {
        launch(krClosingPriceUpdateJob, bizDate(3));

        assertThatThrownBy(() -> launch(krClosingPriceUpdateJob, bizDate(3)))
                .isInstanceOf(org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException.class);
    }

    @Test
    @DisplayName("한국 잡과 미국 잡은 같은 기준일자를 각자 쓸 수 있다 — 별개 잡이다")
    void 두_잡은_서로_독립() throws Exception {
        launch(krClosingPriceUpdateJob, bizDate(4));

        JobExecution us = launch(usClosingPriceUpdateJob, bizDate(4));

        assertThat(us.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }

    // ===== helpers =====

    private String bizDate(int offset) {
        return LocalDate.of(2000, 1, 1).plusDays(bizDateBase + offset).toString();
    }

    private JobExecution launch(Job job, String bizDate) throws Exception {
        JobParameters params = new JobParametersBuilder()
                .addString(ClosingPriceUpdateJobConfig.PARAM_BIZ_DATE, bizDate)
                .toJobParameters();
        JobExecution execution = jobLauncher.run(job, params);
        executions.add(execution);
        return execution;
    }

    @SuppressWarnings("unchecked")
    private List<Long> capturedIds() {
        ArgumentCaptor<List<Long>> captor = ArgumentCaptor.forClass(List.class);
        verify(priceService, atLeastOnce()).updateClosingPrices(captor.capture(), any(LocalDate.class));
        return captor.getAllValues().stream().flatMap(List::stream).toList();
    }

    private Long save(String market, String ticker, Currency currency, Region region, String country) {
        Instrument saved = instrumentRepository.save(Instrument.builder()
                .name("테스트 " + ticker)
                .ticker(ticker)
                .country(country)
                .market(market)
                .currency(currency)
                .assetClass(AssetClass.STOCK)
                .region(region)
                .build());
        createdIds.add(saved.getId());
        return saved.getId();
    }
}
