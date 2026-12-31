package com.portket.app.batch.price;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.service.PriceService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.time.LocalDate;

/**
 * 한 시장권역의 종가를 종목 가격에 반영하는 스텝.
 *
 * <p>한 번의 {@code execute} 가 한 페이지만 처리하고 {@link RepeatStatus#CONTINUABLE} 을 돌려준다.
 * 프레임워크가 페이지마다 트랜잭션을 새로 열고 커밋하므로, 수십 분 걸리는 잡이 커넥션 하나를
 * 끝까지 물고 있는 상황을 피한다. 중간에 죽어도 그때까지의 갱신은 남는다.
 *
 * <p>진행 위치를 스텝 실행 컨텍스트에 남겨 재시작이 처리한 데까지 건너뛰고 이어받는다.
 *
 * <p>종목 하나가 실패해도 잡은 계속 간다 — 가격 출처가 특정 종목을 모르는 일은 정상이다.
 * 다만 시도한 종목이 있는데 하나도 성공하지 못하면 스텝을 실패시킨다. 출처가 통째로 막힌
 * 상태를 성공으로 남기면 그날 평가가 낡은 값으로 조용히 흘러간다.
 */
@Slf4j
@RequiredArgsConstructor
public class ClosingPriceUpdateTasklet implements Tasklet {

    static final String KEY_LAST_ID = "lastInstrumentId";
    static final String KEY_ATTEMPTED = "attempted";
    static final String KEY_SUCCEEDED = "succeeded";

    private final PriceService priceService;
    private final InstrumentRepository instrumentRepository;
    private final MeterRegistry meterRegistry;

    /** 이 잡이 맡는 시장 목록. */
    private final List<String> markets;

    /** 한 트랜잭션이 처리할 종목 수. */
    private final int pageSize;

    /** 로그·지표에 붙는 권역 이름(KR/US). */
    private final String groupLabel;

    @Override
    public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
        String parameter = (String) chunkContext.getStepContext().getJobParameters()
                .get(ClosingPriceUpdateJobConfig.PARAM_BIZ_DATE);
        LocalDate businessDate = LocalDate.parse(parameter);
        ExecutionContext ctx = chunkContext.getStepContext().getStepExecution().getExecutionContext();
        long afterId = ctx.containsKey(KEY_LAST_ID) ? ctx.getLong(KEY_LAST_ID) : 0L;

        List<Instrument> page =
                instrumentRepository.findByMarketInAfterId(markets, afterId, PageRequest.of(0, pageSize));

        if (page.isEmpty()) {
            return finish(ctx);
        }

        List<Long> ids = page.stream().map(Instrument::getId).toList();
        PriceUpdateResult result = priceService.updateClosingPrices(ids, businessDate);

        long attempted = ctx.containsKey(KEY_ATTEMPTED) ? ctx.getLong(KEY_ATTEMPTED) : 0L;
        long succeeded = ctx.containsKey(KEY_SUCCEEDED) ? ctx.getLong(KEY_SUCCEEDED) : 0L;
        attempted += result.getTotalCount();
        succeeded += result.getSuccessCount();

        ctx.putLong(KEY_LAST_ID, page.get(page.size() - 1).getId());
        ctx.putLong(KEY_ATTEMPTED, attempted);
        ctx.putLong(KEY_SUCCEEDED, succeeded);

        contribution.incrementWriteCount(result.getSuccessCount());
        counter("success").increment(result.getSuccessCount());
        counter("failure").increment(result.getTotalCount() - result.getSuccessCount());

        log.info("Closing price page processed");

        return RepeatStatus.CONTINUABLE;
    }

    private RepeatStatus finish(ExecutionContext ctx) {
        long attempted = ctx.containsKey(KEY_ATTEMPTED) ? ctx.getLong(KEY_ATTEMPTED) : 0L;
        long succeeded = ctx.containsKey(KEY_SUCCEEDED) ? ctx.getLong(KEY_SUCCEEDED) : 0L;

        if (attempted > 0 && succeeded == 0) {
            throw new IllegalStateException(
                    "closing-price 전량 실패 group=" + groupLabel + " attempted=" + attempted
                            + " — 가격 출처가 통째로 막힌 상태를 성공으로 남기지 않는다");
        }

        log.info("Closing price update finished");
        return RepeatStatus.FINISHED;
    }

    private Counter counter(String result) {
        return meterRegistry.counter("price.update.symbol", "result", result, "group", groupLabel);
    }
}
