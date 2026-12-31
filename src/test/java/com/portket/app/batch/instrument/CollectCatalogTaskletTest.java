package com.portket.app.batch.instrument;

import com.portket.app.batch.BatchProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.ExecutionContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 수집 스텝의 단위 테스트. 실제 수집기 대신 종료 코드와 출력을 흉내 내는 스크립트를 부른다.
 *
 * <p>외부 네트워크를 타지 않으면서도 스텝이 종료 코드를 어떻게 해석하는지를 잠근다.
 * 특히 "정상 종료했는데 0건" 을 성공으로 넘기지 않는지가 핵심이다 — 이 파이프라인에서
 * 가장 위험한 실패 양상이라 수집기 자체의 최소 행수 게이트에 더해 한 겹 더 둔 것이다.
 */
@DisplayName("종목 카탈로그 수집 스텝")
class CollectCatalogTaskletTest {

    private static final String MARKET = "KRX";
    private static final String BIZ_DATE = "2026-07-28";

    @TempDir
    Path tempDir;

    private BatchProperties properties;

    @BeforeEach
    void setUp() {
        properties = new BatchProperties();
        properties.setWorkDir(tempDir.resolve("work").toString());
    }

    @Test
    @DisplayName("수집기가 종목을 출력하고 정상 종료하면 산출 파일이 생기고 줄 수가 기록된다")
    void 정상_수집은_산출_파일을_남긴다() throws Exception {
        // Arrange
        givenCollector("""
                #!/bin/sh
                echo '{"source":"KRX","ticker":"005930"}'
                echo '{"source":"KRX","ticker":"000660"}'
                exit 0
                """);
        StepContribution contribution = newContribution();

        // Act
        new CollectCatalogTasklet(properties, MARKET, BIZ_DATE).execute(contribution, null);

        // Assert
        Path output = CatalogFilePath.resolve(properties.getWorkDir(), MARKET, BIZ_DATE);
        assertThat(output).exists();
        assertThat(Files.readAllLines(output)).hasSize(2);
        assertThat(contribution.getWriteCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("수집 실패(종료 코드 1)는 스텝을 실패시킨다")
    void 수집_실패는_스텝을_실패시킨다() throws Exception {
        givenCollector("""
                #!/bin/sh
                exit 1
                """);

        assertThatThrownBy(() -> new CollectCatalogTasklet(properties, MARKET, BIZ_DATE)
                .execute(newContribution(), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("수집기 실패");
    }

    @Test
    @DisplayName("인자 오류(종료 코드 2)는 재실행으로 풀리지 않음을 메시지로 구분해 알린다")
    void 인자_오류는_구분되어_보고된다() throws Exception {
        givenCollector("""
                #!/bin/sh
                exit 2
                """);

        assertThatThrownBy(() -> new CollectCatalogTasklet(properties, MARKET, BIZ_DATE)
                .execute(newContribution(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("재실행으로 풀리지 않는다");
    }

    @Test
    @DisplayName("정상 종료했지만 0건이면 실패로 본다 — 조용한 빈 수집이 가장 위험한 회귀다")
    void 정상_종료한_0건은_실패다() throws Exception {
        givenCollector("""
                #!/bin/sh
                exit 0
                """);

        assertThatThrownBy(() -> new CollectCatalogTasklet(properties, MARKET, BIZ_DATE)
                .execute(newContribution(), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("0건");
    }

    @Test
    @DisplayName("수집기가 정해진 시간 안에 끝나지 않으면 강제 종료하고 스텝을 실패시킨다")
    void 타임아웃은_스텝을_실패시킨다() throws Exception {
        givenCollector("""
                #!/bin/sh
                sleep 30
                """);
        properties.getInstrumentCatalog().setCollectorTimeoutSeconds(1);

        assertThatThrownBy(() -> new CollectCatalogTasklet(properties, MARKET, BIZ_DATE)
                .execute(newContribution(), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("타임아웃");
    }

    /** 수집기 자리에 세울 스크립트를 만들고 실행 명령으로 지정한다. */
    private void givenCollector(String script) throws IOException {
        Path file = tempDir.resolve("fake-collector.sh");
        Files.writeString(file, script);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
        properties.getInstrumentCatalog().setCollectorCommand(file.toString());
    }

    /** 스텝 기여도만 확인하면 되므로 잡 실행 스텁 위에 최소 구성으로 만든다. */
    private static StepContribution newContribution() {
        StepExecution stepExecution = new StepExecution("collectCatalogStep", new JobExecution(1L));
        stepExecution.setExecutionContext(new ExecutionContext());
        return new StepContribution(stepExecution);
    }
}
