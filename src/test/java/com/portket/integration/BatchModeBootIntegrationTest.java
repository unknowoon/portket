package com.portket.integration;

import com.portket.app.batch.exchange.ExchangeRateCollectJobConfig;
import com.portket.app.batch.instrument.InstrumentCatalogSyncJobConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** 웹 서버를 띄우지 않는 배치 모드에서도 잡과 실행기가 등록되는지 확인한다. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "app.scheduling.enabled=false"
)
@ActiveProfiles("test")
@DisplayName("배치 전용 실행 모드 부팅")
class BatchModeBootIntegrationTest {

    @Autowired private ApplicationContext context;
    @Autowired private JobLauncher jobLauncher;
    @Autowired private Job instrumentCatalogSyncJob;
    @Autowired private Job exchangeRateCollectJob;

    @Test
    @DisplayName("웹 서버 없이 부팅되고 배치 잡과 실행기가 모두 등록된다")
    void 웹_없이_부팅되고_잡이_등록된다() {
        assertThat(jobLauncher).isNotNull();
        assertThat(instrumentCatalogSyncJob.getName())
                .isEqualTo(InstrumentCatalogSyncJobConfig.JOB_NAME);
        assertThat(exchangeRateCollectJob.getName())
                .isEqualTo(ExchangeRateCollectJobConfig.JOB_NAME);
    }

    @Test
    @DisplayName("웹 전용 설정은 배치 모드에서 로드되지 않는다 — 서블릿 자동설정 부재로 부팅을 막지 않도록")
    void 웹_전용_설정은_로드되지_않는다() {
        assertThat(context.containsBean("securityFilterChain"))
                .as("보안 필터 체인은 서블릿 웹일 때만 필요하다")
                .isFalse();
    }

    @Test
    @DisplayName("시각 트리거를 끄면 스케줄링이 아예 로드되지 않는다 — 잡이 끝나도 프로세스가 살아 있지 않도록")
    void 스케줄링을_끄면_로드되지_않는다() {
        assertThat(context.containsBean("schedulingConfig"))
                .as("스케줄링을 끈 배치 모드에서는 스케줄링 설정이 로드되지 않아야 한다")
                .isFalse();
    }

    @Test
    @DisplayName("내장 트리거도 함께 빠진다 — 외부에서 잡을 인자로 지정해 실행하므로")
    void 내장_트리거는_배치_모드에서_빠진다() {
        assertThat(context.containsBean("batchJobScheduler"))
                .as("외부 실행 모드는 잡을 인자로 지정한다. 내장 트리거가 함께 뜰 이유가 없다")
                .isFalse();
    }
}
