package com.portket.app.batch.instrument;

import com.portket.app.batch.BatchProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 수집기(외부 프로세스)를 실행해 종목 목록을 작업 파일로 확보하는 스텝.
 *
 * <p>수집기는 한 줄에 한 종목씩 JSON 을 표준출력으로 내보내고 표준에러로는 로그만 낸다.
 * 종료 코드 규약은 0=성공, 1=수집 실패 또는 종목 수 미달, 2=인자 오류다.
 * 1 과 2 를 구분해 로그에 남기되 스텝은 둘 다 실패로 끝낸다 — 2 는 재실행으로 풀리지 않으므로
 * 운영자가 로그에서 구분할 수 있어야 한다.
 *
 * <p>산출 파일 경로는 시장·기준일로 결정되므로 다음 스텝이 같은 규칙으로 다시 계산한다.
 * 스텝이 성공하면 재시작 시 프레임워크가 이 스텝을 건너뛰므로 외부를 다시 호출하지 않는다.
 */
@Slf4j
@RequiredArgsConstructor
public class CollectCatalogTasklet implements Tasklet {

    private static final int EXIT_OK = 0;
    private static final int EXIT_COLLECT_FAILED = 1;
    private static final int EXIT_BAD_ARGUMENT = 2;

    private final BatchProperties properties;
    private final String market;
    private final String bizDate;

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) throws Exception {
        Path outputFile = resolveOutputFile();
        Files.createDirectories(outputFile.getParent());

        List<String> command = buildCommand();
        log.info("Catalog collection started");

        Process process = new ProcessBuilder(command)
                .redirectOutput(outputFile.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();

        int timeout = properties.getInstrumentCatalog().getCollectorTimeoutSeconds();
        if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException(
                    "수집기 타임아웃 — market=%s bizDate=%s timeout=%ds".formatted(market, bizDate, timeout));
        }

        int exitCode = process.exitValue();
        long lineCount = countLines(outputFile);

        if (exitCode == EXIT_BAD_ARGUMENT) {
            throw new IllegalArgumentException(
                    "수집기 인자 오류(exit=2) — 재실행으로 풀리지 않는다. 잡 파라미터 확인 필요. market=%s bizDate=%s"
                            .formatted(market, bizDate));
        }
        if (exitCode != EXIT_OK) {
            throw new IllegalStateException(
                    "수집기 실패(exit=%d) — 수집 실패 또는 종목 수 미달. market=%s bizDate=%s lines=%d"
                            .formatted(exitCode, market, bizDate, lineCount));
        }
        if (lineCount == 0) {
            // 수집기가 최소 행수 게이트를 갖고 있으나 방어적으로 한 겹 더 둔다.
            // 조용한 0건 통과가 이 파이프라인에서 가장 위험한 실패 양상이다.
            throw new IllegalStateException(
                    "수집 결과 0건 — market=%s bizDate=%s".formatted(market, bizDate));
        }

        contribution.incrementWriteCount(lineCount);

        log.info("Catalog collection finished");
        return RepeatStatus.FINISHED;
    }

    /** 시장·기준일로 파일명을 정해 같은 회차 재시작이 같은 파일을 가리키도록 한다. */
    private Path resolveOutputFile() {
        return CatalogFilePath.resolve(properties.getWorkDir(), market, bizDate);
    }

    private List<String> buildCommand() {
        List<String> command = new ArrayList<>(
                Arrays.asList(properties.getInstrumentCatalog().getCollectorCommand().trim().split("\\s+")));
        command.add("--market=" + market);
        command.add("--date=" + bizDate);
        return command;
    }

    private static long countLines(Path file) throws IOException {
        File f = file.toFile();
        if (!f.exists() || f.length() == 0) {
            return 0;
        }
        try (var lines = Files.lines(file)) {
            return lines.filter(line -> !line.isBlank()).count();
        }
    }
}
