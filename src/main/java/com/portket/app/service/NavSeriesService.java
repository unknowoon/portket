package com.portket.app.service;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.constant.NavRange;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.ExchangeRate;
import com.portket.app.domain.Holding;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.Transaction;
import com.portket.app.domain.User;
import com.portket.app.dto.NavSeriesOutput;
import com.portket.app.dto.record.NavPoint;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class NavSeriesService {

    private final PortfolioRepository portfolioRepository;
    private final HoldingFinder holdingFinder;
    private final TransactionRepository transactionRepository;
    private final PriceHistoryRepository priceHistoryRepository;
    private final FxConversionService fxConversionService;
    private final BenchmarkSeriesService benchmarkSeriesService;
    private final NavMetricsCalculator metricsCalculator;
    private final Clock clock;

    @Transactional(readOnly = true)
    @Cacheable(
            value = "navSeries",
            key = "T(com.portket.util.system.SecurityUtils).getCurrentUserOrThrow().getId() " +
                  "+ '|ALL|' + #range.name() + '|' + #benchmark.name() + '|' + #interval.name()"
    )
    public NavSeriesOutput getSeries(NavRange range,
                                     String portfolioName,
                                     Benchmark benchmark,
                                     NavInterval interval) {
        User user = SecurityUtils.getCurrentUserOrThrow();

        if (portfolioName != null && !portfolioName.isBlank()) {
            log.info("전체 포트폴리오를 합산합니다.");
        }
        List<Transaction> txs = transactionRepository.findByUserOrderByTransactionDateAscIdAsc(user);

        LocalDate today = LocalDate.now(clock);
        LocalDate firstTxDate = txs.isEmpty() ? null : txs.get(0).getTransactionDate();
        LocalDate from = range.startDate(today, firstTxDate);
        if (from.isAfter(today)) from = today;

        List<LocalDate> businessDays = buildBusinessDays(from, today);
        if (businessDays.isEmpty()) businessDays = List.of(today);

        // 보유 종목 timeline + 종목 set
        Set<Long> instrumentIds = new HashSet<>();
        Map<Long, Instrument> instrumentById = new HashMap<>();
        for (Transaction tx : txs) {
            instrumentIds.add(tx.getInstrument().getId());
            instrumentById.putIfAbsent(tx.getInstrument().getId(), tx.getInstrument());
        }
        // transaction이 비어있는 신규 가입자 — 현재 holdings로 평탄 backfill
        List<Holding> currentHoldings = loadAllHoldings(user);
        for (Holding h : currentHoldings) {
            instrumentIds.add(h.getInstrument().getId());
            instrumentById.putIfAbsent(h.getInstrument().getId(), h.getInstrument());
        }

        Map<Long, Map<LocalDate, BigDecimal>> priceTimeline =
                loadPriceTimeline(new ArrayList<>(instrumentIds), from, today);

        // FX는 v1 단순화 — 모든 영업일에 현재 환율 적용. 다통화 정확도는 v2.
        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMapForHoldings(currentHoldings);
        // currentHoldings에 없지만 transaction에는 있는 종목도 환율 필요할 수 있어 추가 로딩
        Set<com.portket.app.constant.Currency> currencies = new HashSet<>();
        for (Instrument i : instrumentById.values()) currencies.add(i.getCurrency());
        if (!currencies.isEmpty()) {
            fxMap = fxConversionService.loadFxMap(currencies);
        }

        List<NavPoint> dailyNav = buildDailyNav(
                businessDays, txs, currentHoldings, instrumentById, priceTimeline, fxMap);

        List<NavPoint> points = downsample(dailyNav, interval);

        List<NavPoint> benchmarkPoints = null;
        if (benchmark != Benchmark.NONE) {
            benchmarkPoints = benchmarkSeriesService.loadNormalized(benchmark, businessDays, interval);
        }

        var summary = metricsCalculator.compute(points, benchmarkPoints);

        return new NavSeriesOutput(
                range.code(),
                null,                  // v1: portfolioName 항상 null
                interval,
                "KRW",
                benchmark,
                points,
                benchmarkPoints,
                summary
        );
    }

    private List<LocalDate> buildBusinessDays(LocalDate from, LocalDate to) {
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            DayOfWeek dow = d.getDayOfWeek();
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) out.add(d);
        }
        return out;
    }

    private List<Holding> loadAllHoldings(User user) {
        List<Portfolio> portfolios = portfolioRepository.findByUser(user);
        List<Holding> all = new ArrayList<>();
        for (Portfolio p : portfolios) all.addAll(holdingFinder.getListByPortfolio(p));
        return all;
    }

    private Map<Long, Map<LocalDate, BigDecimal>> loadPriceTimeline(
            List<Long> instrumentIds, LocalDate from, LocalDate to) {
        if (instrumentIds.isEmpty()) return Map.of();
        List<PriceHistory> rows = priceHistoryRepository
                .findByInstrumentIdInAndPriceDateBetweenOrderByPriceDateAsc(instrumentIds, from, to);
        Map<Long, Map<LocalDate, BigDecimal>> map = new HashMap<>();
        for (PriceHistory ph : rows) {
            map.computeIfAbsent(ph.getInstrument().getId(), k -> new HashMap<>())
                    .put(ph.getPriceDate(), ph.getClose());
        }
        return map;
    }

    /**
     * 각 영업일의 NAV 점을 구한다.
     * - quantity(d, h): from 이전까지 누적된 tx + from~d 사이 tx 누적 합. tx 0건이면 현재 holdings로 backfill.
     * - close(d, h): priceTimeline lookup. 없으면 직전 영업일 close 그대로 (forward-fill).
     * - cash(d): tx의 cash flow 누적. tx 0건이면 0.
     */
    private List<NavPoint> buildDailyNav(
            List<LocalDate> days,
            List<Transaction> txs,
            List<Holding> currentHoldings,
            Map<Long, Instrument> instrumentById,
            Map<Long, Map<LocalDate, BigDecimal>> priceTimeline,
            Map<String, ExchangeRate> fxMap) {

        // 종목별 quantity 누적 상태
        Map<Long, BigDecimal> quantities = new HashMap<>();
        // 종목별 직전 close (forward-fill용)
        Map<Long, BigDecimal> lastClose = new HashMap<>();
        BigDecimal cash = BigDecimal.ZERO;

        boolean txEmpty = txs.isEmpty();
        if (txEmpty) {
            for (Holding h : currentHoldings) {
                quantities.put(h.getInstrument().getId(), h.getQuantity());
            }
        }

        // tx 포인터 — 영업일을 진행하며 누적 적용
        int txIdx = 0;

        // forward-fill 시드: from 이전의 마지막 close가 있으면 시드 가능하나, v1은 첫 영업일에 데이터 없으면 0
        List<NavPoint> result = new ArrayList<>(days.size());
        for (LocalDate d : days) {
            // 그날 자정까지의 모든 tx 적용
            if (!txEmpty) {
                while (txIdx < txs.size() && !txs.get(txIdx).getTransactionDate().isAfter(d)) {
                    Transaction tx = txs.get(txIdx++);
                    applyTransaction(tx, quantities);
                    cash = applyCashFlow(cash, tx);
                }
            }

            // 종가 갱신 (있으면 lastClose 업데이트)
            for (Long iid : quantities.keySet()) {
                Map<LocalDate, BigDecimal> series = priceTimeline.get(iid);
                if (series != null) {
                    BigDecimal c = series.get(d);
                    if (c != null) lastClose.put(iid, c);
                }
            }

            BigDecimal nav = cash;
            for (Map.Entry<Long, BigDecimal> e : quantities.entrySet()) {
                BigDecimal qty = e.getValue();
                if (qty == null || qty.signum() == 0) continue;
                BigDecimal close = lastClose.get(e.getKey());
                if (close == null) continue;
                BigDecimal nativeValue = qty.multiply(close);
                Instrument inst = instrumentById.get(e.getKey());
                if (inst == null) continue;
                BigDecimal krw = fxConversionService.toKrw(nativeValue, inst.getCurrency(), fxMap);
                nav = nav.add(krw);
            }

            result.add(new NavPoint(d, nav));
        }
        return result;
    }

    private void applyTransaction(Transaction tx, Map<Long, BigDecimal> quantities) {
        Long iid = tx.getInstrument().getId();
        BigDecimal qty = tx.getQuantity() == null ? BigDecimal.ZERO : tx.getQuantity();
        TransactionType type = tx.getTransactionType();
        BigDecimal cur = quantities.getOrDefault(iid, BigDecimal.ZERO);
        switch (type) {
            case BUY -> quantities.put(iid, cur.add(qty));
            case SELL -> quantities.put(iid, cur.subtract(qty));
            // DIVIDEND/DEPOSIT/WITHDRAWAL/FEE/TAX는 수량 영향 없음
            default -> { /* no-op */ }
        }
    }

    private BigDecimal applyCashFlow(BigDecimal cash, Transaction tx) {
        BigDecimal amt = tx.getAmount() == null ? BigDecimal.ZERO : tx.getAmount();
        return switch (tx.getTransactionType()) {
            case DEPOSIT, SELL, DIVIDEND -> cash.add(amt);
            case WITHDRAWAL, BUY, FEE, TAX -> cash.subtract(amt);
        };
    }

    private List<NavPoint> downsample(List<NavPoint> daily, NavInterval interval) {
        if (interval == NavInterval.DAILY || daily.isEmpty()) return daily;

        // 그룹키별 마지막 포인트 (TreeMap으로 키 순서 보장)
        TreeMap<String, NavPoint> bucket = new TreeMap<>();
        for (NavPoint p : daily) {
            String key = bucketKey(p.date(), interval);
            bucket.put(key, p);   // 같은 키에 마지막으로 들어온 게 그룹의 마지막 영업일
        }
        return new ArrayList<>(bucket.values());
    }

    private String bucketKey(LocalDate d, NavInterval interval) {
        return switch (interval) {
            case WEEKLY -> {
                int year = d.get(IsoFields.WEEK_BASED_YEAR);
                int week = d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
                yield String.format("%04d-W%02d", year, week);
            }
            case MONTHLY -> YearMonth.from(d).toString();
            case DAILY -> d.toString();
        };
    }
}
