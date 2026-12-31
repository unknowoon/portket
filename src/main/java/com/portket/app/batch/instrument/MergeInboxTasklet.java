package com.portket.app.batch.instrument;

import com.portket.app.service.InstrumentInboxMergeService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;

/**
 * 대기 테이블의 미머지 행을 종목 마스터로 반영하는 스텝.
 *
 * <p>머지 로직 자체는 기존 서비스를 그대로 호출한다. 이미 멱등하고 통합 테스트가 있어
 * 다시 만들 이유가 없다. 이 스텝이 하는 일은 배치 실행 맥락에 결과를 남기는 것뿐이다.
 */
@Slf4j
@RequiredArgsConstructor
public class MergeInboxTasklet implements Tasklet {

    private final InstrumentInboxMergeService mergeService;
    private final MeterRegistry meterRegistry;

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            InstrumentInboxMergeService.MergeResult result = mergeService.merge();
            log.info("instrument-inbox merge completed: scanned={} created={} existing={}",
                    result.inboxScanned(), result.instrumentsCreated(), result.instrumentsExisting());

            createdCounter().increment(result.instrumentsCreated());
            existingCounter().increment(result.instrumentsExisting());

            contribution.incrementWriteCount(result.instrumentsCreated());
            chunkContext.getStepContext().getStepExecution().getExecutionContext()
                    .putInt("instrumentsCreated", result.instrumentsCreated());
            return RepeatStatus.FINISHED;
        } catch (Exception e) {
            abortedCounter().increment();
            throw e;
        } finally {
            sample.stop(jobTimer());
        }
    }

    private Counter createdCounter() {
        return meterRegistry.counter("instrument.inbox.merge", "result", "created");
    }

    private Counter existingCounter() {
        return meterRegistry.counter("instrument.inbox.merge", "result", "existing");
    }

    private Counter abortedCounter() {
        return meterRegistry.counter("instrument.inbox.merge.aborted");
    }

    private Timer jobTimer() {
        return Timer.builder("instrument.inbox.merge.job")
                .description("instrument_inbox -> instruments daily merge job")
                .register(meterRegistry);
    }
}
