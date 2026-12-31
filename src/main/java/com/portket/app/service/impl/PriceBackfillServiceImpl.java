package com.portket.app.service.impl;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceBackfillResult;
import com.portket.app.dto.PriceBackfillResult.SymbolCoverage;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.service.PriceBackfillService;
import com.portket.app.service.PriceService;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.DailyHistory;
import com.portket.app.service.provider.YahooFinancePriceProvider;
import com.portket.exception.ProviderFailure;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 미국 과거 종가 backfill orchestrator.
 *
 * <p>구조: 이 빈은 Yahoo I/O 만 담당하고 클래스/메서드 레벨 {@code @Transactional} 이 없다.
 * DB 쓰기는 다른 빈인 {@link PriceService#writeHistoricalCloses}(per-instrument {@code @Transactional})
 * 에 위임하므로 Spring 프록시가 종목당 짧은 쓰기 트랜잭션을 실제로 연다. Yahoo 호출은 그 위임 전에
 * 끝나 트랜잭션 밖이다. 한 종목의 실패가 다음 종목을 막지 않는다(부분 성공·격리).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PriceBackfillServiceImpl implements PriceBackfillService {

    /** Yahoo range 고정(1년). 엔드포인트 비노출. */
    static final String BACKFILL_RANGE = "1y";
    /** fullScan=false 기본 배치 상한(max 미지정 시). */
    static final int BACKFILL_BATCH_DEFAULT = 50;
    /** 심볼당 완충 지연(Yahoo 429 rate-limit 완화). */
    private static final long PER_SYMBOL_SLEEP_MS = 100L;
    /** write 대상 시장 — buildSymbol US 분기 / InstrumentInboxMerge US_MARKETS 와 정합. */
    private static final Set<String> US_MARKETS = Set.of("NASDAQ", "NYSE", "AMEX");
    /** 커버리지/오늘 산출용 대표 US 시장(모두 America/New_York 동일 존). */
    private static final String US_ZONE_MARKET = "NASDAQ";

    private final PriceService priceService;
    private final YahooFinancePriceProvider yahooProvider;
    private final InstrumentRepository instrumentRepository;
    private final PriceHistoryRepository priceHistoryRepository;
    private final MarketTradingDayResolver resolver;
    private final Clock clock;

    /** 인-JVM 동시가드 — 단일 컨테이너 전제. */
    private final ReentrantLock lock = new ReentrantLock();

    @Override
    public PriceBackfillResult backfillUsHistory(boolean fullScan, int maxInstruments) {
        if (!lock.tryLock()) {
            log.warn("A price history update is already running");
            return alreadyRunning(fullScan);
        }
        try {
            LocalDate todayNy = resolver.todayIn(US_ZONE_MARKET, clock);
            LocalDate windowStart = todayNy.minusYears(1);

            List<Instrument> targets;
            if (fullScan) {
                targets = instrumentRepository.findAllUsInstruments();
            } else {
                int limit = maxInstruments > 0 ? maxInstruments : BACKFILL_BATCH_DEFAULT;
                targets = instrumentRepository.findUsInstrumentsByCoverageAsc(
                        windowStart, todayNy, PageRequest.of(0, limit));
            }
            log.info("Price history update started");
            return process(targets, fullScan);
        } finally {
            lock.unlock();
        }
    }

    @Override
    public PriceBackfillResult backfillUsHistory(List<Long> instrumentIds) {
        if (!lock.tryLock()) {
            log.warn("Backfill already running — rejecting concurrent id-list request");
            return alreadyRunning(false);
        }
        try {
            List<Instrument> targets = (instrumentIds == null || instrumentIds.isEmpty())
                    ? List.of()
                    : instrumentRepository.findAllById(instrumentIds);
            log.info("Price history update started");
            return process(targets, false);
        } finally {
            lock.unlock();
        }
    }

    /**
     * 종목별로 Yahoo I/O(트랜잭션 밖) → writeHistoricalCloses(짧은 per-instrument 트랜잭션) → coverage 집계.
     * fetch/write 실패는 종목 단위로 격리해 나머지 진행을 막지 않는다.
     */
    private PriceBackfillResult process(List<Instrument> targets, boolean fullScan) {
        List<SymbolCoverage> coverage = new ArrayList<>();
        int succeeded = 0;
        int failed = 0;
        int skippedNonUs = 0;
        int skippedComplete = 0;
        int totalInserted = 0;

        // fullScan 완비-스킵 기대치 — US 시장은 전부 뉴욕 존이라 한 번만 계산.
        // 캘린더 미보유 연도가 창에 끼면 empty → 스킵 없이 전량 재수집(보수적).
        OptionalInt expectedTradingDays = OptionalInt.empty();
        if (fullScan) {
            LocalDate scanToday = resolver.todayIn(US_ZONE_MARKET, clock);
            expectedTradingDays = resolver.exactTradingDayCount(
                    US_ZONE_MARKET, scanToday.minusYears(1), scanToday);
        }

        for (Instrument instrument : targets) {
            String market = instrument.getMarket();

            // 비-US 가드 — 지정-id 모드에서 비-US 가 섞일 수 있다. Yahoo 미호출, 제외 기록.
            if (market == null || !US_MARKETS.contains(market.toUpperCase())) {
                skippedNonUs++;
                coverage.add(new SymbolCoverage(
                        instrument.getId(), instrument.getTicker(), market,
                        0, 0, 0, 0, 0, null, null, false, "비-US market: " + market));
                continue;
            }

            String symbol = instrument.getTicker(); // US = Yahoo ticker 직결(buildSymbol 미사용)
            LocalDate todayNy = resolver.todayIn(market, clock);
            LocalDate windowStart = todayNy.minusYears(1);

            // 0) fullScan 완비 스킵 — 기대 거래일 수를 정확히 아는 경우에 한해, 창 내 보유
            //    행수가 기대치 이상이면 Yahoo 미호출로 건너뛴다. 이미 100% 채워진 종목에
            //    매번 1년치를 재요청해 429 를 유발하던 낭비 제거. 불확실하면 재수집.
            if (fullScan && expectedTradingDays.isPresent()) {
                long have = priceHistoryRepository
                        .countByInstrumentIdAndPriceDateGreaterThanEqualAndPriceDateLessThan(
                                instrument.getId(), windowStart, todayNy);
                if (have >= expectedTradingDays.getAsInt()) {
                    skippedComplete++;
                    coverage.add(new SymbolCoverage(
                            instrument.getId(), symbol, market,
                            0, 0, 0, (int) have, 0, null, null, false,
                            "완비 — fetch 생략 (보유 " + have + "/" + expectedTradingDays.getAsInt() + " 거래일)"));
                    continue; // Yahoo 미호출 — 완충 sleep 도 불필요
                }
            }

            // 1) Yahoo I/O — 트랜잭션 밖. 실패 시 해당 종목만 failed, 나머지 계속.
            DailyHistory history;
            try {
                history = yahooProvider.getDailyHistory(symbol, BACKFILL_RANGE);
            } catch (Exception ex) {
                failed++;
                log.warn("Price history lookup failed");
                coverage.add(new SymbolCoverage(
                        instrument.getId(), symbol, market,
                        0, 0, 0, 0, 0, null, null, true, ProviderFailure.history(ex)));
                sleepQuietly();
                continue;
            }

            // 2) DB 쓰기 — per-instrument 트랜잭션(다른 빈 호출 → 프록시가 새 트랜잭션). 실패도 격리.
            try {
                PriceService.InstrumentWriteOutcome outcome = priceService.writeHistoricalCloses(
                        instrument, history.closes(), windowStart, todayNy);
                succeeded++;
                totalInserted += outcome.insertedDays();
                coverage.add(new SymbolCoverage(
                        instrument.getId(), symbol, market,
                        history.rawPoints(), history.nullSkipped(),
                        outcome.insertedDays(), outcome.existingDays(), outcome.todaySkipped(),
                        outcome.firstDate(), outcome.lastDate(), false, null));
            } catch (Exception ex) {
                failed++;
                log.error("Price history write failed");
                coverage.add(new SymbolCoverage(
                        instrument.getId(), symbol, market,
                        history.rawPoints(), history.nullSkipped(),
                        0, 0, 0, null, null, false, "Price history write failed"));
            }
            sleepQuietly();
        }

        return PriceBackfillResult.builder()
                .totalInstruments(targets.size())
                .succeededInstruments(succeeded)
                .failedInstruments(failed)
                .skippedNonUs(skippedNonUs)
                .skippedComplete(skippedComplete)
                .totalDaysInserted(totalInserted)
                .alreadyRunning(false)
                .fullScan(fullScan)
                .range(BACKFILL_RANGE)
                .backfillTime(LocalDateTime.now(clock))
                .coverage(coverage)
                .build();
    }

    private PriceBackfillResult alreadyRunning(boolean fullScan) {
        return PriceBackfillResult.builder()
                .alreadyRunning(true)
                .fullScan(fullScan)
                .range(BACKFILL_RANGE)
                .backfillTime(LocalDateTime.now(clock))
                .coverage(List.of())
                .build();
    }

    /** 심볼당 완충 지연. 인터럽트되면 플래그만 복원하고 조용히 빠져나온다(백필 진행 유지). */
    private void sleepQuietly() {
        try {
            Thread.sleep(PER_SYMBOL_SLEEP_MS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
