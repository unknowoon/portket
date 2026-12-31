package com.portket.app.repository.jooq;

import lombok.RequiredArgsConstructor;
import org.jooq.CaseConditionStep;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.portket.jooq.generated.Tables.INSTRUMENTS;
import static com.portket.jooq.generated.Tables.PRICE_HISTORY;

/** 종가 배치 전용 저장. 100개당 잠금·이력 UPSERT·현재가 UPDATE 각 한 문장을 실행한다. */
@Repository
@RequiredArgsConstructor
public class ClosingPriceJooqQuery {

    private static final int BATCH_SIZE = 100;

    private final DSLContext dsl;
    private final Clock clock;

    /** 모든 묶음은 호출자의 페이지 트랜잭션에 참여하며 실패 시 함께 롤백한다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void upsertCloses(LocalDate businessDate, Map<Long, BigDecimal> closes) {
        Objects.requireNonNull(businessDate, "businessDate");
        closes.forEach((id, close) -> {
            if (id == null || close == null || close.signum() <= 0) {
                throw new IllegalArgumentException("종가에는 종목 ID와 양수 가격이 필요합니다.");
            }
        });
        List<Map.Entry<Long, BigDecimal>> rows = closes.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList();
        Instant now = clock.instant();
        LocalDateTime historyTime = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        OffsetDateTime instrumentTime = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);

        for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
            List<Map.Entry<Long, BigDecimal>> page = rows.subList(start, Math.min(start + BATCH_SIZE, rows.size()));
            List<Long> ids = page.stream().map(Map.Entry::getKey).toList();

            // 외부 가격 조회가 끝난 뒤 잠근다. 서로 다른 날짜의 배치도 같은 종목을 순서대로 쓴다.
            dsl.select(INSTRUMENTS.ID).from(INSTRUMENTS)
                    .where(INSTRUMENTS.ID.in(ids)).orderBy(INSTRUMENTS.ID.asc()).forUpdate().fetch();

            CaseConditionStep<BigDecimal> prices = DSL.when(INSTRUMENTS.ID.eq(page.get(0).getKey()),
                    page.get(0).getValue());
            for (int index = 1; index < page.size(); index++) {
                prices = prices.when(INSTRUMENTS.ID.eq(page.get(index).getKey()), page.get(index).getValue());
            }
            Field<BigDecimal> currentPrice = prices.otherwise(INSTRUMENTS.CURRENT_PRICE)
                    .cast(INSTRUMENTS.CURRENT_PRICE.getDataType());
            // 이력을 넣기 전 새 날짜인지 확인한다. 새 거래일은 같은 가격이어도 수집 시각을 갱신한다.
            dsl.update(INSTRUMENTS)
                    .set(INSTRUMENTS.CURRENT_PRICE, currentPrice)
                    .set(INSTRUMENTS.UPDATED_AT, instrumentTime)
                    .where(INSTRUMENTS.ID.in(ids))
                    .and(INSTRUMENTS.CURRENT_PRICE.isDistinctFrom(currentPrice)
                            .or(DSL.notExists(dsl.selectOne().from(PRICE_HISTORY)
                                    .where(PRICE_HISTORY.INSTRUMENT_ID.eq(INSTRUMENTS.ID))
                                    .and(PRICE_HISTORY.PRICE_DATE.eq(businessDate)))))
                    .andNotExists(dsl.selectOne().from(PRICE_HISTORY)
                            .where(PRICE_HISTORY.INSTRUMENT_ID.eq(INSTRUMENTS.ID))
                            .and(PRICE_HISTORY.PRICE_DATE.gt(businessDate)))
                    .execute();

            var insert = dsl.insertInto(PRICE_HISTORY, PRICE_HISTORY.INSTRUMENT_ID,
                    PRICE_HISTORY.PRICE_DATE, PRICE_HISTORY.CLOSE,
                    PRICE_HISTORY.CREATED_AT, PRICE_HISTORY.UPDATED_AT);
            for (Map.Entry<Long, BigDecimal> row : page) {
                insert.values(row.getKey(), businessDate, row.getValue(), historyTime, historyTime);
            }
            insert.onConflict(PRICE_HISTORY.INSTRUMENT_ID, PRICE_HISTORY.PRICE_DATE)
                    .doUpdate()
                    .set(PRICE_HISTORY.CLOSE, DSL.excluded(PRICE_HISTORY.CLOSE))
                    .set(PRICE_HISTORY.UPDATED_AT, historyTime)
                    .where(PRICE_HISTORY.CLOSE.isDistinctFrom(DSL.excluded(PRICE_HISTORY.CLOSE)))
                    .execute();
        }
    }
}
