package com.portket.app.batch.instrument;

import com.portket.app.domain.InstrumentInbox;
import com.portket.app.repository.InstrumentInboxRepository;
import com.portket.app.repository.jooq.InstrumentCatalogJooqQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 대기 테이블 적재. 같은 (출처, 기준일, 단축코드) 가 이미 있으면 건너뛴다.
 *
 * <p>덮어쓰지 않는 이유: 이미 머지된 행을 갱신하면 머지 표식이 흔들려 같은 종목이
 * 다시 머지 대상이 된다. 같은 기준일의 재수집은 같은 스냅샷이므로 덮어쓸 실익도 없다.
 *
 * <p>기존 키는 스텝 시작 시 한 번에 올린다. 건별 조회를 하면 전 종목 수만큼 왕복이 늘어난다.
 * 같은 회차 안에서 중복 줄이 들어오는 경우도 이 집합으로 함께 걸러진다.
 */
@Slf4j
public class InstrumentInboxWriter implements ItemWriter<InstrumentInbox>, StepExecutionListener {

    private final InstrumentInboxRepository repository;
    private final InstrumentCatalogJooqQuery catalogQuery;
    private final String source;
    private final LocalDate bizDate;

    private Set<String> knownTickers = Set.of();
    private int inserted;
    private int duplicated;

    public InstrumentInboxWriter(InstrumentInboxRepository repository, InstrumentCatalogJooqQuery catalogQuery,
                                 String source, LocalDate bizDate) {
        this.repository = repository;
        this.catalogQuery = catalogQuery;
        this.source = source;
        this.bizDate = bizDate;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        knownTickers = new HashSet<>(repository.findTickersBySourceAndBizDate(source, bizDate));
        inserted = 0;
        duplicated = 0;
        log.info("Catalog import started");
    }

    @Override
    public void write(Chunk<? extends InstrumentInbox> chunk) {
        List<InstrumentInbox> newRows = new ArrayList<>();
        Set<String> newTickers = new HashSet<>();
        int chunkDuplicates = 0;
        for (InstrumentInbox row : chunk) {
            if (knownTickers.contains(row.getTicker()) || !newTickers.add(row.getTicker())) {
                chunkDuplicates++;
                continue;
            }
            newRows.add(row);
        }
        catalogQuery.insertInbox(newRows);
        knownTickers.addAll(newTickers);
        inserted += newRows.size();
        duplicated += chunkDuplicates;

        // DB 커밋이 실패해 같은 chunk를 재시도해도 메모리의 중복 키가 적재를 막지 않는다.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            int duplicateCount = chunkDuplicates;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        knownTickers.removeAll(newTickers);
                        inserted -= newRows.size();
                        duplicated -= duplicateCount;
                    }
                }
            });
        }
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        log.info("Catalog import finished");

        stepExecution.getExecutionContext().putInt("inserted", inserted);
        stepExecution.getExecutionContext().putInt("duplicated", duplicated);

        // 조용한 0건 통과 차단. 다만 같은 회차를 다시 돌려 전량이 중복으로 걸러진 경우는
        // 정상이므로, 넣은 것도 없고 중복으로 거른 것도 없을 때만 실패로 본다.
        //
        // 종료 코드(ExitStatus)만 바꾸면 스텝 상태(BatchStatus)는 COMPLETED 로 남아
        // 뒤 스텝이 그대로 이어진다. 실패로 확정하려면 상태를 함께 내려야 한다.
        if (inserted == 0 && duplicated == 0) {
            log.error("수집된 종목이 없어 가져오기를 중단했습니다.");
            stepExecution.setStatus(BatchStatus.FAILED);
            return ExitStatus.FAILED;
        }
        return ExitStatus.COMPLETED;
    }
}
