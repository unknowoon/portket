package com.portket.app.service.impl;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.jooq.ClosingPriceJooqQuery;
import com.portket.app.service.PriceService;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.app.service.provider.DailyClose;
import com.portket.app.service.provider.PriceProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PriceServiceImpl implements PriceService {

    private final List<PriceProvider> providers;
    private final InstrumentRepository instrumentRepository;
    private final PriceHistoryRepository priceHistoryRepository;
    private final ClosingPriceJooqQuery closingPriceJooqQuery;
    private final MarketTradingDayResolver resolver;
    private final Clock clock;

    @Override
    public BigDecimal getPrice(String symbol) {
        for (PriceProvider provider : providers) {
            if (provider.isEnabled() && provider.supports(symbol)) {
                try {
                    return provider.getPrice(symbol);
                } catch (Exception e) {
                    log.warn("Price provider unavailable");
                }
            }
        }
        throw new RuntimeException("No provider found or all providers failed for symbol: " + symbol);
    }

    @Override
    public Map<String, BigDecimal> getPrices(List<String> symbols) {
        Map<String, BigDecimal> allPrices = new HashMap<>();
        
        for (PriceProvider provider : providers) {
            if (!provider.isEnabled()) {
                continue;
            }
            
            List<String> supportedSymbols = symbols.stream()
                .filter(symbol -> !allPrices.containsKey(symbol)) // 이미 조회된 심볼 제외
                .filter(provider::supports)
                .collect(Collectors.toList());
                
            if (!supportedSymbols.isEmpty()) {
                try {
                    Map<String, BigDecimal> providerPrices = provider.getPrices(supportedSymbols);
                    allPrices.putAll(providerPrices);
                    log.info("Price provider responded");
                } catch (Exception e) {
                    log.warn("Price provider unavailable");
                }
            }
        }
        
        return allPrices;
    }

    @Override
    @Transactional
    public PriceUpdateResult updateAllPrices() {
        List<Instrument> instruments = instrumentRepository.findAll();
        return updateInstrumentPrices(instruments);
    }

    @Override
    @Transactional
    public PriceUpdateResult updatePrices(List<Long> instrumentIds) {
        List<Instrument> instruments = instrumentRepository.findAllById(instrumentIds);
        return updateInstrumentPrices(instruments);
    }

    @Override
    @Transactional
    public PriceUpdateResult updatePricesByMarkets(Collection<String> markets) {
        if (markets == null || markets.isEmpty()) {
            return updateInstrumentPrices(List.of());
        }
        return updateInstrumentPrices(instrumentRepository.findByMarketIn(markets));
    }

    @Override
    @Transactional
    public PriceUpdateResult updateClosingPrices(List<Long> instrumentIds, LocalDate businessDate) {
        if (businessDate == null) {
            throw new IllegalArgumentException("종가 수집 기준일이 필요합니다");
        }
        Map<ZoneId, List<Instrument>> groups = new LinkedHashMap<>();
        for (Instrument instrument : instrumentRepository.findAllById(instrumentIds)) {
            ZoneId zone = resolver.zoneOf(instrument.getMarket())
                    .orElseThrow(() -> new IllegalArgumentException("종가 수집을 지원하지 않는 시장입니다"));
            LocalDateTime marketNow = LocalDateTime.ofInstant(clock.instant(), zone);
            LocalTime closeTime = zone.getId().equals("Asia/Seoul") ? LocalTime.of(15, 30) : LocalTime.of(16, 0);
            if (businessDate.isAfter(marketNow.toLocalDate())) {
                throw new IllegalArgumentException("아직 마감되지 않은 거래일의 종가는 수집할 수 없습니다");
            }
            if (!resolver.isTradingDay(instrument.getMarket(), businessDate)) {
                continue;
            }
            if (businessDate.equals(marketNow.toLocalDate()) && marketNow.toLocalTime().isBefore(closeTime)) {
                throw new IllegalArgumentException("아직 마감되지 않은 거래일의 종가는 수집할 수 없습니다");
            }
            groups.computeIfAbsent(zone, ignored -> new ArrayList<>()).add(instrument);
        }

        int totalCount = 0;
        int successCount = 0;
        List<String> failedSymbols = new ArrayList<>();
        Map<Long, BigDecimal> pricesToWrite = new LinkedHashMap<>();
        for (Map.Entry<ZoneId, List<Instrument>> group : groups.entrySet()) {
            Map<String, DailyClose> closes = new HashMap<>();
            List<Instrument> instruments = group.getValue();
            totalCount += instruments.size();
            for (PriceProvider provider : providers) {
                if (!provider.isEnabled()) {
                    continue;
                }
                List<String> symbols = instruments.stream().map(this::buildSymbol)
                        .filter(symbol -> !closes.containsKey(symbol)).filter(provider::supportsDailyClose).distinct().toList();
                if (symbols.isEmpty()) {
                    continue;
                }
                try {
                    provider.getDailyCloses(symbols, businessDate, group.getKey()).forEach((symbol, close) -> {
                        if (close != null && businessDate.equals(close.date())
                                && close.close() != null && close.close().signum() > 0) {
                            closes.put(symbol, close);
                        }
                    });
                } catch (Exception e) {
                    log.warn("Closing price provider unavailable");
                }
            }
            for (Instrument instrument : instruments) {
                String symbol = buildSymbol(instrument);
                DailyClose close = closes.get(symbol);
                if (close == null || (close.sourceMarket() != null
                        && !close.sourceMarket().equalsIgnoreCase(instrument.getMarket()))) {
                    failedSymbols.add(symbol);
                    continue;
                }
                pricesToWrite.put(instrument.getId(), close.close());
                successCount++;
            }
        }
        if (!pricesToWrite.isEmpty()) {
            // 이 경로에서는 JPA 엔티티를 수정하지 않는다. flush가 bulk 현재가를 덮지 않도록 한다.
            closingPriceJooqQuery.upsertCloses(businessDate, pricesToWrite);
        }
        return PriceUpdateResult.builder().totalCount(totalCount).successCount(successCount)
                .failedCount(totalCount - successCount).failedSymbols(failedSymbols).errors(List.of())
                .updateTime(LocalDateTime.now(clock)).build();
    }

    /**
     * 과거 일별 종가 시계열을 결측 날짜에 한해 멱등 적재(백필 전용, additive).
     * per-instrument 짧은 트랜잭션 — orchestrator(별도 빈)가 호출하므로 프록시가 새 트랜잭션을 연다.
     * 기존 forward 경로가 심어 둔 private {@link #upsertClose}(find-or-build) 를 결측 날짜에만 재사용한다.
     */
    @Override
    @Transactional
    public InstrumentWriteOutcome writeHistoricalCloses(
            Instrument instrument, List<DailyClose> series, LocalDate windowStart, LocalDate todayNy) {
        Map<LocalDate, BigDecimal> deduped = new LinkedHashMap<>();
        if (series != null) {
            for (DailyClose dc : series) {
                if (dc == null || dc.date() == null || dc.close() == null) {
                    continue;
                }
                deduped.put(dc.date(), dc.close()); // 같은 날짜 재등장 시 나중 값이 이긴다
            }
        }

        // 보유일 배치 조회(N+1 회피) — 결측(insert) vs 기존(보존) 분류용.
        // 조회 하한을 windowStart 로 두되, 혹시 windowStart 이전 봉이 있으면 그 봉도 덮지 않도록 하한을 낮춘다.
        LocalDate queryFrom = windowStart;
        for (LocalDate d : deduped.keySet()) {
            if (d.isBefore(todayNy) && d.isBefore(queryFrom)) {
                queryFrom = d;
            }
        }
        LocalDate queryToInclusive = todayNy.minusDays(1); // [queryFrom, todayNy)
        Set<LocalDate> owned = queryToInclusive.isBefore(queryFrom)
                ? new HashSet<>()
                : priceHistoryRepository
                        .findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                                instrument.getId(), queryFrom, queryToInclusive)
                        .stream()
                        .map(PriceHistory::getPriceDate)
                        .collect(Collectors.toCollection(HashSet::new));

        int insertedDays = 0;
        int existingDays = 0;
        int todaySkipped = 0;
        LocalDate firstDate = null;
        LocalDate lastDate = null;

        for (Map.Entry<LocalDate, BigDecimal> e : deduped.entrySet()) {
            LocalDate date = e.getKey();
            if (!date.isBefore(todayNy)) {
                // date >= todayNy → forward 수집 담당. 장중 부분봉 보호로 건드리지 않는다.
                todaySkipped++;
                continue;
            }
            if (owned.contains(date)) {
                // 기존 보유일 — 덮지 않는다(기존 데이터 보존).
                existingDays++;
                continue;
            }
            // 결측 날짜만 insert. upsertClose 는 find-or-build 라 UNIQUE 위반 없이 새 행을 만든다.
            upsertClose(instrument, e.getValue(), date);
            insertedDays++;
            if (firstDate == null || date.isBefore(firstDate)) {
                firstDate = date;
            }
            if (lastDate == null || date.isAfter(lastDate)) {
                lastDate = date;
            }
        }

        return new InstrumentWriteOutcome(insertedDays, existingDays, todaySkipped, firstDate, lastDate);
    }

    private PriceUpdateResult updateInstrumentPrices(List<Instrument> instruments) {
        int totalCount = instruments.size();
        int successCount = 0;
        List<String> failedSymbols = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        
        log.info("Starting price update for {} instruments", totalCount);
        
        // 심볼 목록 생성 (ticker 기반)
        List<String> symbols = instruments.stream()
            .map(this::buildSymbol)
            .collect(Collectors.toList());
        
        // 가격 일괄 조회
        Map<String, BigDecimal> prices = getPrices(symbols);
        
        // 각 Instrument 업데이트
        for (Instrument instrument : instruments) {
            try {
                String symbol = buildSymbol(instrument);
                BigDecimal price = prices.get(symbol);
                
                if (price != null) {
                    // JPA entity 수정 - dirty checking 활용
                    instrument.updateCurrentPrice(price);
                    // 거래소 현지 거래일 좌표로 종가 이력 UPSERT — 크립토/FX 는 현행 LocalDate.now() 유지.
                    // (provider 는 close 만 반환하므로 open/high/low/volume 은 null)
                    LocalDate writeDate = resolver.resolveWriteDate(instrument.getMarket(), clock);
                    upsertClose(instrument, price, writeDate);
                    successCount++;
                    log.debug("Updated instrument price");
                } else {
                    failedSymbols.add(symbol);
                    errors.add("No price data found for " + symbol);
                }
            } catch (Exception e) {
                String symbol = buildSymbol(instrument);
                failedSymbols.add(symbol);
                errors.add("Price update failed");
                log.error("Could not update instrument price");
            }
        }
        
        int failedCount = totalCount - successCount;
        
        PriceUpdateResult result = PriceUpdateResult.builder()
            .totalCount(totalCount)
            .successCount(successCount)
            .failedCount(failedCount)
            .updateTime(LocalDateTime.now())
            .failedSymbols(failedSymbols)
            .errors(errors)
            .build();
        
        log.info("Price update completed: {}/{} successful ({}%)", 
            successCount, totalCount, result.getSuccessRate());
        
        return result;
    }
    
    private void upsertClose(Instrument instrument, BigDecimal close, LocalDate writeDate) {
        PriceHistory row = priceHistoryRepository
                .findByInstrumentIdAndPriceDate(instrument.getId(), writeDate)
                .orElseGet(() -> PriceHistory.builder()
                        .instrument(instrument)
                        .priceDate(writeDate)
                        .close(close)
                        .build());
        row.updateClose(close);
        priceHistoryRepository.save(row);
    }

    /**
     * Instrument 정보를 기반으로 Provider가 인식할 수 있는 심볼을 생성.
     * 패키지 가시 — 단위 테스트(PriceServiceImplTest)가 분기를 직접 검증한다.
     */
    String buildSymbol(Instrument instrument) {
        String ticker = instrument.getTicker();
        String market = instrument.getMarket();
        
        // 암호화폐 (Upbit)
        if ("UPBIT".equalsIgnoreCase(market)) {
            return "UPBIT:" + ticker;
        }
        
        // 환율
        if ("FOREX".equalsIgnoreCase(market)) {
            return "EXCHANGE:" + ticker;
        }
        
        // 주식 - 한국 주식은 .KS 또는 .KQ 접미사 추가
        if ("KOSPI".equalsIgnoreCase(market)) {
            return ticker + ".KS";
        }
        if ("KOSDAQ".equalsIgnoreCase(market)) {
            return ticker + ".KQ";
        }
        if ("KOSDAQ GLOBAL".equalsIgnoreCase(market)) {
            return ticker + ".KQ";
        }

        if ("NASDAQ".equalsIgnoreCase(market)
            || "NYSE".equalsIgnoreCase(market)
            || "AMEX".equalsIgnoreCase(market)) {
            return ticker;
        }

        return ticker;
    }
}
