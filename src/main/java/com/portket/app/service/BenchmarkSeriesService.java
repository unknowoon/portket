package com.portket.app.service;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.dto.record.NavPoint;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * 벤치마크 시계열 로딩.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BenchmarkSeriesService {

    private final InstrumentRepository instrumentRepository;
    private final PriceHistoryRepository priceHistoryRepository;

    @Transactional(readOnly = true)
    public List<NavPoint> loadNormalized(Benchmark benchmark, List<LocalDate> businessDays, NavInterval interval) {
        if (benchmark == Benchmark.NONE || businessDays.isEmpty()) return List.of();
        if (benchmark == Benchmark.SP500) {
            throw new BizException(ErrorCode.INVALID_INPUT, "SP500 벤치마크는 v1에서 지원하지 않습니다.");
        }

        Optional<Instrument> instOpt = instrumentRepository.findByTicker(benchmark.ticker());
        if (instOpt.isEmpty()) {
            log.warn("Benchmark instrument not registered");
            return List.of();
        }
        Instrument inst = instOpt.get();
        LocalDate from = businessDays.get(0);
        LocalDate to = businessDays.get(businessDays.size() - 1);

        List<PriceHistory> rows = priceHistoryRepository
                .findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(inst.getId(), from, to);
        if (rows.isEmpty()) {
            log.warn("Benchmark history is empty");
            return List.of();
        }

        Map<LocalDate, BigDecimal> closeMap = new HashMap<>();
        for (PriceHistory ph : rows) closeMap.put(ph.getPriceDate(), ph.getClose());

        // forward-fill로 영업일별 종가 시계열 생성
        BigDecimal lastClose = null;
        Map<LocalDate, BigDecimal> filled = new TreeMap<>();
        for (LocalDate d : businessDays) {
            BigDecimal c = closeMap.get(d);
            if (c != null) lastClose = c;
            if (lastClose != null) filled.put(d, lastClose);
        }
        if (filled.isEmpty()) return List.of();

        BigDecimal base = filled.values().iterator().next();
        if (base.signum() == 0) return List.of();

        // base를 100으로 정규화
        List<NavPoint> daily = new ArrayList<>(filled.size());
        for (Map.Entry<LocalDate, BigDecimal> e : filled.entrySet()) {
            BigDecimal norm = e.getValue().multiply(BigDecimal.valueOf(100))
                    .divide(base, 4, RoundingMode.HALF_UP);
            daily.add(new NavPoint(e.getKey(), norm));
        }

        return downsample(daily, interval);
    }

    private List<NavPoint> downsample(List<NavPoint> daily, NavInterval interval) {
        if (interval == NavInterval.DAILY || daily.isEmpty()) return daily;
        TreeMap<String, NavPoint> bucket = new TreeMap<>();
        for (NavPoint p : daily) {
            String key = switch (interval) {
                case WEEKLY -> {
                    int year = p.date().get(IsoFields.WEEK_BASED_YEAR);
                    int week = p.date().get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
                    yield String.format("%04d-W%02d", year, week);
                }
                case MONTHLY -> YearMonth.from(p.date()).toString();
                case DAILY -> p.date().toString();
            };
            bucket.put(key, p);
        }
        return new ArrayList<>(bucket.values());
    }
}
