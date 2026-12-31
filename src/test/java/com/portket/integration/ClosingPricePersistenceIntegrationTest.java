package com.portket.integration;

import com.portket.jooq.generated.tables.records.PriceHistoryRecord;
import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.jooq.ClosingPriceJooqQuery;
import com.portket.util.TestDataBuilder;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.portket.jooq.generated.Tables.INSTRUMENTS;
import static com.portket.jooq.generated.Tables.PRICE_HISTORY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("종가 bulk 저장 PostgreSQL 통합 테스트")
class ClosingPricePersistenceIntegrationTest {

    private static final LocalDate DATE = LocalDate.of(2026, 10, 1);

    @Autowired private ClosingPriceJooqQuery writer;
    @Autowired private InstrumentRepository instruments;
    @Autowired private PriceHistoryRepository priceHistory;
    @Autowired private DSLContext dsl;
    @Autowired private PlatformTransactionManager transactionManager;

    private final List<Long> fixtureIds = new ArrayList<>();
    private TransactionTemplate transaction;

    @BeforeEach
    void setUp() {
        transaction = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanUpOnlyThisTestsFixtures() {
        transaction.executeWithoutResult(status -> {
            dsl.deleteFrom(PRICE_HISTORY).where(PRICE_HISTORY.INSTRUMENT_ID.in(fixtureIds)).execute();
            dsl.deleteFrom(INSTRUMENTS).where(INSTRUMENTS.ID.in(fixtureIds)).execute();
        });
    }

    @Test
    void sameDayRerunIsIdempotentAndCorrectionPreservesOhlcvAndCreationTime() {
        Long first = createInstrument();
        Long second = createInstrument();
        transaction.executeWithoutResult(status -> priceHistory.saveAndFlush(PriceHistory.builder()
                .instrument(instruments.getReferenceById(first)).priceDate(DATE)
                .close(new BigDecimal("100"))
                .open(new BigDecimal("90")).high(new BigDecimal("110"))
                .low(new BigDecimal("80")).volume(12345L).build()));
        PriceHistoryRecord original = history(first, DATE);

        write(DATE, Map.of(first, new BigDecimal("123.4567"), second, new BigDecimal("250")));
        PriceHistoryRecord saved = history(first, DATE);
        var savedInstrument = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(first)).fetchSingle();
        assertThat(saved.getClose()).isEqualByComparingTo("123.4567");
        assertThat(savedInstrument.getCurrentPrice()).isEqualByComparingTo("123.46");
        assertThat(history(second, DATE).getClose()).isEqualByComparingTo("250");

        write(DATE, Map.of(first, new BigDecimal("123.4567"), second, new BigDecimal("250")));
        assertThat(history(first, DATE).getUpdatedAt()).isEqualTo(saved.getUpdatedAt());
        assertThat(dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(first)).fetchSingle().getUpdatedAt())
                .isEqualTo(savedInstrument.getUpdatedAt());

        write(DATE, Map.of(first, new BigDecimal("124.25")));
        PriceHistoryRecord corrected = history(first, DATE);
        assertThat(dsl.fetchCount(PRICE_HISTORY, PRICE_HISTORY.INSTRUMENT_ID.in(first, second)))
                .isEqualTo(2);
        assertThat(corrected.getId()).isEqualTo(original.getId());
        assertThat(corrected.getCreatedAt()).isEqualTo(original.getCreatedAt());
        assertThat(corrected.getOpen()).isEqualByComparingTo("90");
        assertThat(corrected.getHigh()).isEqualByComparingTo("110");
        assertThat(corrected.getLow()).isEqualByComparingTo("80");
        assertThat(corrected.getVolume()).isEqualTo(12345L);
        assertThat(corrected.getClose()).isEqualByComparingTo("124.25");
        assertThat(currentPrice(first)).isEqualByComparingTo("124.25");
        assertThat(currentPrice(second)).isEqualByComparingTo("250");
    }

    @Test
    void newTradingDateWithSameCloseRefreshesTheCollectionTimestamp() {
        Long id = createInstrument();
        write(DATE.minusDays(1), Map.of(id, new BigDecimal("150")));
        OffsetDateTime previousCollection = OffsetDateTime.parse("2026-09-30T20:00:00Z");
        dsl.update(INSTRUMENTS).set(INSTRUMENTS.UPDATED_AT, previousCollection)
                .where(INSTRUMENTS.ID.eq(id)).execute();

        write(DATE, Map.of(id, new BigDecimal("150")));

        var updated = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(id)).fetchSingle();
        assertThat(updated.getCurrentPrice()).isEqualByComparingTo("150");
        assertThat(updated.getUpdatedAt()).isAfter(previousCollection);
        assertThat(history(id, DATE).getClose()).isEqualByComparingTo("150");
    }

    @Test
    void olderCloseIsStoredWithoutReplacingNewerCurrentPriceOrTimestamp() {
        Long id = createInstrument();
        write(DATE.plusDays(1), Map.of(id, new BigDecimal("220")));
        var latest = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(id)).fetchSingle();

        write(DATE, Map.of(id, new BigDecimal("100")));

        assertThat(history(id, DATE).getClose()).isEqualByComparingTo("100");
        assertThat(history(id, DATE.plusDays(1)).getClose()).isEqualByComparingTo("220");
        var current = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(id)).fetchSingle();
        assertThat(current.getCurrentPrice()).isEqualByComparingTo("220");
        assertThat(current.getUpdatedAt()).isEqualTo(latest.getUpdatedAt());
    }

    @Test
    void newerCloseReplacesCurrentPriceAndPreservesOtherInstrumentAndClassification() {
        Long target = createInstrument();
        Long untouched = createInstrument();
        transaction.executeWithoutResult(status -> instruments.findById(target).orElseThrow()
                .updateClassification(AssetClass.ETF, null, Region.US));
        write(DATE.minusDays(1), Map.of(target, new BigDecimal("110"), untouched, new BigDecimal("190")));
        var originalTarget = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(target)).fetchSingle();
        var originalUntouched = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(untouched)).fetchSingle();

        write(DATE, Map.of(target, new BigDecimal("130.12")));

        var updated = dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(target)).fetchSingle();
        assertThat(updated.getCurrentPrice()).isEqualByComparingTo("130.12");
        assertThat(updated.getAssetClass()).isEqualTo("ETF");
        assertThat(updated.getRegion()).isEqualTo("US");
        assertThat(updated.getTicker()).isEqualTo(originalTarget.getTicker());
        assertThat(updated.getName()).isEqualTo(originalTarget.getName());
        assertThat(updated.getCreatedAt()).isEqualTo(originalTarget.getCreatedAt());
        assertThat(history(target, DATE.minusDays(1)).getClose()).isEqualByComparingTo("110");
        assertThat(dsl.selectFrom(INSTRUMENTS).where(INSTRUMENTS.ID.eq(untouched)).fetchSingle())
                .isEqualTo(originalUntouched);
        assertThat(dsl.fetchCount(PRICE_HISTORY, PRICE_HISTORY.INSTRUMENT_ID.eq(untouched)))
                .isEqualTo(1);
    }

    @Test
    void failureInSecondSqlBatchRollsBackFirstBatchAndJpaChangesInTheSamePage() {
        Map<Long, BigDecimal> closes = new LinkedHashMap<>();
        transaction.executeWithoutResult(status -> {
            for (int index = 0; index < 101; index++) {
                Long id = createInstrument();
                closes.put(id, new BigDecimal("120"));
            }
        });
        Long first = fixtureIds.get(0);
        // 이력 numeric(14,4)에는 들어가지만 현재가 numeric(10,2)에는 들어가지 않는다.
        closes.put(fixtureIds.get(100), new BigDecimal("100000000.00"));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            instruments.findById(first).orElseThrow().updateClassification(AssetClass.ETF, null, Region.US);
            instruments.flush();
            writer.upsertCloses(DATE, closes);
        })).hasRootCauseInstanceOf(SQLException.class);

        assertThat(dsl.fetchCount(PRICE_HISTORY, PRICE_HISTORY.INSTRUMENT_ID.in(fixtureIds))).isZero();
        assertThat(dsl.select(INSTRUMENTS.CURRENT_PRICE).from(INSTRUMENTS)
                .where(INSTRUMENTS.ID.in(fixtureIds)).fetch(INSTRUMENTS.CURRENT_PRICE))
                .hasSize(101).allSatisfy(price -> assertThat(price).isEqualByComparingTo("200"));
        assertThat(instruments.findById(first).orElseThrow().getAssetClass()).isEqualTo(AssetClass.STOCK);
    }

    private Long createInstrument() {
        Instrument instrument = instruments.saveAndFlush(TestDataBuilder.createInstrument(
                "CLOSE", "Closing persistence", new BigDecimal("200")));
        fixtureIds.add(instrument.getId());
        return instrument.getId();
    }

    private void write(LocalDate date, Map<Long, BigDecimal> closes) {
        transaction.executeWithoutResult(status -> writer.upsertCloses(date, closes));
    }

    private PriceHistoryRecord history(Long id, LocalDate date) {
        return dsl.selectFrom(PRICE_HISTORY).where(PRICE_HISTORY.INSTRUMENT_ID.eq(id))
                .and(PRICE_HISTORY.PRICE_DATE.eq(date)).fetchSingle();
    }

    private BigDecimal currentPrice(Long id) {
        return dsl.select(INSTRUMENTS.CURRENT_PRICE).from(INSTRUMENTS)
                .where(INSTRUMENTS.ID.eq(id)).fetchSingle(INSTRUMENTS.CURRENT_PRICE);
    }
}
