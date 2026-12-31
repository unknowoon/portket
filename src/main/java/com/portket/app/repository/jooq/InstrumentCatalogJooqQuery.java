package com.portket.app.repository.jooq;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.InstrumentInbox;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.portket.jooq.generated.Tables.INSTRUMENTS;
import static com.portket.jooq.generated.Tables.INSTRUMENT_INBOX;

/** Catalog bulk operations. A VALUES statement avoids an IDENTITY insert round trip per row. */
@Repository
@RequiredArgsConstructor
public class InstrumentCatalogJooqQuery {

    private static final int BATCH_SIZE = 500;

    private final DSLContext dsl;

    public record InstrumentKey(String market, String ticker) {}

    /** Only new natural keys are supplied. A concurrent conflict fails rather than replacing the raw snapshot. */
    @Transactional
    public void insertInbox(List<InstrumentInbox> rows) {
        LocalDateTime receivedAt = LocalDateTime.ofInstant(Instant.now(), ZoneOffset.UTC);
        for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
            var insert = dsl.insertInto(INSTRUMENT_INBOX,
                    INSTRUMENT_INBOX.SOURCE, INSTRUMENT_INBOX.BIZ_DATE, INSTRUMENT_INBOX.TICKER,
                    INSTRUMENT_INBOX.NAME, INSTRUMENT_INBOX.CURRENCY, INSTRUMENT_INBOX.ISIN,
                    INSTRUMENT_INBOX.RAW_JSON, INSTRUMENT_INBOX.RECEIVED_AT);
            for (InstrumentInbox row : rows.subList(start, Math.min(start + BATCH_SIZE, rows.size()))) {
                insert.values(row.getSource(), row.getBizDate(), row.getTicker(), row.getName(),
                        row.getCurrency(), row.getIsin(), JSONB.valueOf(row.getRawJson()), receivedAt);
            }
            insert.execute();
        }
    }

    public Set<InstrumentKey> findExistingKeys(Collection<InstrumentKey> keys) {
        List<InstrumentKey> candidates = List.copyOf(keys);
        Set<InstrumentKey> existing = new HashSet<>();
        for (int start = 0; start < candidates.size(); start += BATCH_SIZE) {
            var keyRows = candidates.subList(start, Math.min(start + BATCH_SIZE, candidates.size()))
                    .stream().map(key -> DSL.row(key.market(), key.ticker())).toList();
            existing.addAll(dsl.select(INSTRUMENTS.MARKET, INSTRUMENTS.TICKER)
                    .from(INSTRUMENTS)
                    .where(DSL.row(INSTRUMENTS.MARKET, INSTRUMENTS.TICKER).in(keyRows))
                    .fetch(record -> new InstrumentKey(record.value1(), record.value2())));
        }
        return existing;
    }

    /** Existing master rows, including prices and user classifications, are never updated. */
    @Transactional
    public void insertInstruments(List<Instrument> instruments) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        for (int start = 0; start < instruments.size(); start += BATCH_SIZE) {
            var insert = dsl.insertInto(INSTRUMENTS,
                    INSTRUMENTS.NAME, INSTRUMENTS.TICKER, INSTRUMENTS.COUNTRY, INSTRUMENTS.MARKET,
                    INSTRUMENTS.CURRENCY, INSTRUMENTS.ASSET_CLASS, INSTRUMENTS.REGION,
                    INSTRUMENTS.CREATED_AT, INSTRUMENTS.UPDATED_AT);
            for (Instrument row : instruments.subList(start, Math.min(start + BATCH_SIZE, instruments.size()))) {
                insert.values(row.getName(), row.getTicker(), row.getCountry(), row.getMarket(),
                        row.getCurrency().name(), row.getAssetClass().name(),
                        row.getRegion() == null ? null : row.getRegion().name(), now, now);
            }
            insert.execute();
        }
    }

    @Transactional
    public void markMerged(List<Long> ids, Instant at) {
        for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
            dsl.update(INSTRUMENT_INBOX)
                    .set(INSTRUMENT_INBOX.MERGED_AT, LocalDateTime.ofInstant(at, ZoneOffset.UTC))
                    .where(INSTRUMENT_INBOX.ID.in(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()))))
                    .and(INSTRUMENT_INBOX.MERGED_AT.isNull())
                    .execute();
        }
    }
}
