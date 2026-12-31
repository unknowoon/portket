package com.portket.integration;

import com.portket.app.batch.instrument.InstrumentInboxWriter;
import com.portket.app.domain.InstrumentInbox;
import com.portket.app.repository.InstrumentInboxRepository;
import com.portket.app.repository.jooq.InstrumentCatalogJooqQuery;
import com.portket.app.service.InstrumentInboxMergeService;
import org.jooq.DSLContext;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;
import org.jooq.impl.DefaultExecuteListenerProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.item.Chunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.portket.jooq.generated.Tables.INSTRUMENTS;
import static com.portket.jooq.generated.Tables.INSTRUMENT_INBOX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

/** Real PostgreSQL transactions: bulk SQL must retain snapshot and rollback semantics. */
@SpringBootTest
@ActiveProfiles("test")
class InstrumentCatalogBulkIntegrationTest {

    private static final LocalDate BIZ_DATE = LocalDate.of(2026, 5, 26);

    @Autowired private DSLContext dsl;
    @Autowired private InstrumentInboxRepository inboxRepository;
    @Autowired private InstrumentInboxMergeService mergeService;
    @Autowired private PlatformTransactionManager transactionManager;
    @SpyBean private InstrumentCatalogJooqQuery catalogQuery;

    private final List<String> executedSql = new ArrayList<>();
    private ExecuteListenerProvider[] originalListeners;
    private TransactionTemplate transaction;
    private String prefix;

    @BeforeEach
    void setUp() {
        prefix = "CB" + UUID.randomUUID().toString().substring(0, 6);
        transaction = new TransactionTemplate(transactionManager);
        originalListeners = dsl.configuration().executeListenerProviders();
        List<ExecuteListenerProvider> listeners = new ArrayList<>(Arrays.asList(originalListeners));
        listeners.add(new DefaultExecuteListenerProvider(new ExecuteListener() {
            @Override
            public void executeStart(ExecuteContext context) {
                executedSql.add(context.sql());
            }
        }));
        dsl.configuration().set(listeners.toArray(ExecuteListenerProvider[]::new));
    }

    @AfterEach
    void tearDown() {
        reset(catalogQuery);
        dsl.configuration().set(originalListeners);
        dsl.deleteFrom(INSTRUMENT_INBOX).where(INSTRUMENT_INBOX.TICKER.startsWith(prefix)).execute();
        dsl.deleteFrom(INSTRUMENTS).where(INSTRUMENTS.TICKER.startsWith(prefix)).execute();
    }

    @Test
    void writerKeepsTheFirstSnapshotAndBatchesAcrossChunkBoundaries() {
        transaction.executeWithoutResult(status -> {
            String existingTicker = prefix + "OLD";
            catalogQuery.insertInbox(List.of(row(existingTicker, "원본")));
            LocalDateTime mergedAt = LocalDateTime.of(2026, 5, 26, 1, 2);
            dsl.update(INSTRUMENT_INBOX).set(INSTRUMENT_INBOX.MERGED_AT, mergedAt)
                    .where(INSTRUMENT_INBOX.TICKER.eq(existingTicker)).execute();

            InstrumentInboxWriter writer = writer();
            StepExecution step = step();
            writer.beforeStep(step);
            List<InstrumentInbox> first = new ArrayList<>(rows(501));
            first.add(row(existingTicker, "덮어쓰면 안 됨"));
            first.add(row(prefix + "0", "chunk 내부 중복"));
            executedSql.clear();
            writer.write(new Chunk<>(first));
            writer.write(new Chunk<>(List.of(row(prefix + "0", "다음 chunk 중복"), row(prefix + "NEXT", "추가"))));
            writer.afterStep(step);

            assertThat(executedSql).hasSize(3); // 501 VALUES는 2회, 다음 신규 1건은 1회.
            assertThat(ownInboxCount()).isEqualTo(503);
            assertThat(step.getExecutionContext().getInt("inserted")).isEqualTo(502);
            assertThat(step.getExecutionContext().getInt("duplicated")).isEqualTo(3);
            var original = dsl.selectFrom(INSTRUMENT_INBOX)
                    .where(INSTRUMENT_INBOX.TICKER.eq(existingTicker)).fetchSingle();
            assertThat(original.getName()).isEqualTo("원본");
            assertThat(original.getRawJson().data()).contains("원본");
            assertThat(original.getMergedAt()).isEqualTo(mergedAt);
            assertThat(original.getReceivedAt()).isNotNull();
            assertThat(dsl.select(INSTRUMENT_INBOX.NAME).from(INSTRUMENT_INBOX)
                    .where(INSTRUMENT_INBOX.TICKER.eq(prefix + "0")).fetchSingle().value1())
                    .isEqualTo("종목 0");
            status.setRollbackOnly();
        });
    }

    @Test
    void writerCanRetryTheSameChunkAfterItsTransactionRollsBack() {
        InstrumentInboxWriter writer = writer();
        StepExecution step = step();
        writer.beforeStep(step);
        Chunk<InstrumentInbox> chunk = new Chunk<>(List.of(row(prefix + "RETRY", "재시도")));

        transaction.executeWithoutResult(status -> {
            writer.write(chunk);
            assertThat(ownInboxCount()).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(ownInboxCount()).isZero();

        transaction.executeWithoutResult(status -> {
            writer.write(chunk);
            assertThat(ownInboxCount()).isEqualTo(1);
            writer.afterStep(step);
            assertThat(step.getExecutionContext().getInt("inserted")).isEqualTo(1);
            assertThat(step.getExecutionContext().getInt("duplicated")).isZero();
            status.setRollbackOnly();
        });
    }

    @Test
    void writerDeduplicatesOnlyWithinTheSameSourceAndBusinessDate() {
        transaction.executeWithoutResult(status -> {
            String ticker = prefix + "SCOPED";
            catalogQuery.insertInbox(List.of(
                    InstrumentInbox.builder().source("NYSE").bizDate(BIZ_DATE).ticker(ticker)
                            .name("다른 출처").currency("USD").rawJson("{}").build(),
                    InstrumentInbox.builder().source("NASDAQ").bizDate(BIZ_DATE.minusDays(1)).ticker(ticker)
                            .name("이전 날짜").currency("USD").rawJson("{}").build()));
            InstrumentInboxWriter writer = writer();
            StepExecution step = step();
            writer.beforeStep(step);
            writer.write(new Chunk<>(List.of(row(ticker, "이번 원본"))));
            writer.afterStep(step);

            assertThat(ownInboxCount()).isEqualTo(3);
            assertThat(step.getExecutionContext().getInt("inserted")).isEqualTo(1);
            assertThat(step.getExecutionContext().getInt("duplicated")).isZero();
            status.setRollbackOnly();
        });
    }

    @Test
    void mergeUsesBulkStatementsAndPreservesExistingPricesAndClassification() {
        transaction.executeWithoutResult(status -> {
            List<InstrumentInbox> rows = new ArrayList<>(rows(501));
            // 같은 시장·ticker의 다른 날짜 원본은 첫 행으로 한 번만 생성한다.
            rows.add(InstrumentInbox.builder().source("NASDAQ").bizDate(BIZ_DATE.plusDays(1))
                    .ticker(prefix + "0").name("나중 이름").currency("USD").rawJson("{}").build());
            rows.add(row(prefix + "KEEP", "수집 이름"));
            rows.add(InstrumentInbox.builder().source("MIRAEASSET_INGESTION").bizDate(BIZ_DATE)
                    .ticker(prefix + "REVIEW").name("검수 대기").currency("KRW").rawJson("{}").build());
            catalogQuery.insertInbox(rows);
            dsl.insertInto(INSTRUMENTS, INSTRUMENTS.NAME, INSTRUMENTS.TICKER, INSTRUMENTS.COUNTRY,
                            INSTRUMENTS.MARKET, INSTRUMENTS.CURRENCY, INSTRUMENTS.CURRENT_PRICE,
                            INSTRUMENTS.ASSET_CLASS, INSTRUMENTS.SECTOR, INSTRUMENTS.REGION)
                    .values("사용자 이름", prefix + "KEEP", "US", "NASDAQ", "USD", new BigDecimal("123.45"),
                            "ETF", "TECHNOLOGY", "US").execute();
            var before = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.TICKER.eq(prefix + "KEEP")).fetchSingle();
            executedSql.clear();

            var result = mergeService.merge();

            // 501개 신규라도 조회·신규 INSERT·처리 UPDATE가 각각 500행 단위다.
            assertThat(executedSql.size()).isLessThanOrEqualTo(3 * ((result.inboxScanned() + 499) / 500));
            assertThat(result.instrumentsCreated()).isGreaterThanOrEqualTo(501);
            assertThat(result.instrumentsExisting()).isGreaterThanOrEqualTo(2);
            assertThat(dsl.fetchCount(INSTRUMENTS, INSTRUMENTS.TICKER.startsWith(prefix))).isEqualTo(502);
            assertThat(dsl.fetchCount(INSTRUMENT_INBOX, INSTRUMENT_INBOX.TICKER.startsWith(prefix)
                    .and(INSTRUMENT_INBOX.MERGED_AT.isNull()))).isEqualTo(1);
            assertThat(dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.TICKER.eq(prefix + "KEEP")).fetchSingle())
                    .isEqualTo(before);
            assertThat(dsl.select(INSTRUMENTS.NAME).from(INSTRUMENTS)
                    .where(INSTRUMENTS.TICKER.eq(prefix + "0")).fetchSingle().value1()).isEqualTo("종목 0");
            status.setRollbackOnly();
        });
    }

    @Test
    void aFailureAfterBulkMarkingRollsBackBothInstrumentsAndInboxMarkers() {
        catalogQuery.insertInbox(rows(501));
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Simulated failure after merged_at update");
        }).when(catalogQuery).markMerged(anyList(), any(Instant.class));

        assertThatThrownBy(() -> mergeService.merge()).hasRootCauseInstanceOf(IllegalStateException.class);

        assertThat(dsl.fetchCount(INSTRUMENTS, INSTRUMENTS.TICKER.startsWith(prefix))).isZero();
        assertThat(ownInboxCount()).isEqualTo(501);
        assertThat(dsl.fetchCount(INSTRUMENT_INBOX, INSTRUMENT_INBOX.TICKER.startsWith(prefix)
                .and(INSTRUMENT_INBOX.MERGED_AT.isNotNull()))).isZero();
    }

    @Test
    void databaseFailureInALaterInsertBatchDoesNotLeavePartialInstruments() {
        List<InstrumentInbox> rows = new ArrayList<>(rows(500));
        // Inbox는 200자, master는 100자: 두 번째 INSERT에서 실제 DB 제약 오류를 낸다.
        rows.add(row(prefix + "INVALID", "X".repeat(101)));
        catalogQuery.insertInbox(rows);

        assertThatThrownBy(() -> mergeService.merge()).hasRootCauseInstanceOf(java.sql.SQLException.class);

        assertThat(dsl.fetchCount(INSTRUMENTS, INSTRUMENTS.TICKER.startsWith(prefix))).isZero();
        assertThat(ownInboxCount()).isEqualTo(501);
        assertThat(dsl.fetchCount(INSTRUMENT_INBOX, INSTRUMENT_INBOX.TICKER.startsWith(prefix)
                .and(INSTRUMENT_INBOX.MERGED_AT.isNotNull()))).isZero();
    }

    private InstrumentInboxWriter writer() {
        return new InstrumentInboxWriter(inboxRepository, catalogQuery, "NASDAQ", BIZ_DATE);
    }

    private StepExecution step() {
        return new StepExecution("loadCatalogStep", new JobExecution(1L));
    }

    private List<InstrumentInbox> rows(int size) {
        return IntStream.range(0, size).mapToObj(i -> row(prefix + i, "종목 " + i)).toList();
    }

    private InstrumentInbox row(String ticker, String name) {
        return InstrumentInbox.builder().source("NASDAQ").bizDate(BIZ_DATE)
                .ticker(ticker).name(name).currency("USD").rawJson("{\"name\":\"" + name + "\"}").build();
    }

    private int ownInboxCount() {
        return dsl.fetchCount(INSTRUMENT_INBOX, INSTRUMENT_INBOX.TICKER.startsWith(prefix));
    }
}
