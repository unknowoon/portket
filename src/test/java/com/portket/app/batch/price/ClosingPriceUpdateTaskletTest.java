package com.portket.app.batch.price;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.service.PriceService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.item.ExecutionContext;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("종가 반영 스텝")
class ClosingPriceUpdateTaskletTest {

    private static final List<String> KR_MARKETS = List.of("KOSPI", "KOSDAQ", "KOSDAQ GLOBAL");
    private static final int PAGE_SIZE = 2;
    private static final LocalDate BUSINESS_DATE = LocalDate.of(2026, 10, 1);

    @Mock
    private PriceService priceService;
    @Mock
    private InstrumentRepository instrumentRepository;

    private MeterRegistry meterRegistry;
    private ClosingPriceUpdateTasklet tasklet;
    private StepExecution stepExecution;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        tasklet = new ClosingPriceUpdateTasklet(
                priceService, instrumentRepository, meterRegistry, KR_MARKETS, PAGE_SIZE, "KR");
        stepExecution = new StepExecution("krClosingPriceStep",
                new JobExecution(1L, new JobParametersBuilder()
                        .addString("bizDate", BUSINESS_DATE.toString()).toJobParameters()));
    }

    @Test
    @DisplayName("한 페이지를 처리하면 다음 호출로 이어지도록 CONTINUABLE 을 돌려준다")
    void 한_페이지_처리후_계속() {
        givenPage(0L, instruments(1L, 2L));
        when(priceService.updateClosingPrices(List.of(1L, 2L), BUSINESS_DATE)).thenReturn(result(2, 2));

        RepeatStatus status = execute();

        assertThat(status).isEqualTo(RepeatStatus.CONTINUABLE);
        verify(priceService).updateClosingPrices(List.of(1L, 2L), BUSINESS_DATE);
    }

    @Test
    @DisplayName("페이지마다 마지막 id 를 남겨 다음 호출이 그 뒤부터 읽는다")
    void 진행위치를_이어받는다() {
        // OFFSET 페이징이면 같은 트랜잭션 밖에서 갱신이 섞일 때 행을 건너뛰거나 두 번 읽는다.
        // 마지막 id 를 이어받는 방식임을 잠근다.
        givenPage(0L, instruments(10L, 20L));
        when(priceService.updateClosingPrices(List.of(10L, 20L), BUSINESS_DATE)).thenReturn(result(2, 2));
        execute();

        givenPage(20L, instruments(30L));
        when(priceService.updateClosingPrices(List.of(30L), BUSINESS_DATE)).thenReturn(result(1, 1));
        execute();

        verify(instrumentRepository).findByMarketInAfterId(eq(KR_MARKETS), eq(20L), any(Pageable.class));
    }

    @Test
    @DisplayName("읽을 종목이 없으면 종료한다")
    void 대상이_없으면_종료() {
        givenPage(0L, List.of());

        assertThat(execute()).isEqualTo(RepeatStatus.FINISHED);
        verify(priceService, never()).updateClosingPrices(anyList(), any(LocalDate.class));
    }

    @Test
    @DisplayName("일부만 실패하면 잡은 계속 간다 — 출처가 특정 종목을 모르는 건 정상이다")
    void 부분실패는_통과() {
        givenPage(0L, instruments(1L, 2L));
        when(priceService.updateClosingPrices(List.of(1L, 2L), BUSINESS_DATE)).thenReturn(result(2, 1));
        execute();

        givenPage(2L, List.of());
        assertThat(execute()).isEqualTo(RepeatStatus.FINISHED);
    }

    @Test
    @DisplayName("시도한 종목이 있는데 하나도 성공하지 못하면 스텝을 실패시킨다")
    void 전량실패는_스텝_실패() {
        // 출처가 통째로 막힌 상태를 성공으로 남기면 그날 평가가 낡은 값으로 조용히 흘러간다.
        givenPage(0L, instruments(1L, 2L));
        when(priceService.updateClosingPrices(List.of(1L, 2L), BUSINESS_DATE)).thenReturn(result(2, 0));
        execute();

        givenPage(2L, List.of());
        assertThatThrownBy(this::execute)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("전량 실패");
    }

    @Test
    @DisplayName("대상이 아예 없는 경우는 실패가 아니다")
    void 대상_0건은_실패가_아니다() {
        givenPage(0L, List.of());

        assertThat(execute()).isEqualTo(RepeatStatus.FINISHED);
    }

    @Test
    @DisplayName("성공·실패 수를 권역 태그가 붙은 심볼 카운터에 기록한다")
    void 지표를_권역별로_기록() {
        givenPage(0L, instruments(1L, 2L, 3L));
        when(priceService.updateClosingPrices(List.of(1L, 2L, 3L), BUSINESS_DATE)).thenReturn(result(3, 2));

        execute();

        assertThat(meterRegistry.counter("price.update.symbol", "result", "success", "group", "KR").count())
                .isEqualTo(2.0);
        assertThat(meterRegistry.counter("price.update.symbol", "result", "failure", "group", "KR").count())
                .isEqualTo(1.0);
    }

    @Test
    @DisplayName("설정한 시장 목록만 조회 대상으로 넘긴다")
    void 지정한_시장만_조회() {
        givenPage(0L, List.of());

        execute();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> captor = ArgumentCaptor.forClass(Collection.class);
        verify(instrumentRepository).findByMarketInAfterId(captor.capture(), eq(0L), any(Pageable.class));
        assertThat(captor.getValue()).containsExactlyElementsOf(KR_MARKETS);
    }

    // ===== helpers =====

    private RepeatStatus execute() {
        StepContribution contribution = stepExecution.createStepContribution();
        ChunkContext chunkContext = new ChunkContext(new StepContext(stepExecution));
        RepeatStatus status = tasklet.execute(contribution, chunkContext);
        stepExecution.apply(contribution);
        return status;
    }

    private void givenPage(long afterId, List<Instrument> page) {
        when(instrumentRepository.findByMarketInAfterId(eq(KR_MARKETS), eq(afterId), any(Pageable.class)))
                .thenReturn(page);
    }

    private static List<Instrument> instruments(Long... ids) {
        List<Instrument> list = new ArrayList<>();
        for (Long id : ids) {
            Instrument i = Instrument.builder().build();
            org.springframework.test.util.ReflectionTestUtils.setField(i, "id", id);
            list.add(i);
        }
        return list;
    }

    private static PriceUpdateResult result(int total, int success) {
        return PriceUpdateResult.builder()
                .totalCount(total)
                .successCount(success)
                .failedSymbols(List.of())
                .build();
    }

    /** 진행 위치는 스텝 실행 컨텍스트에 남는다 — 재시작이 처리한 데까지 건너뛰고 이어받는다. */
    @SuppressWarnings("unused")
    private ExecutionContext ctx() {
        return stepExecution.getExecutionContext();
    }
}
