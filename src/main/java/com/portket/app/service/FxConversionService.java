package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.ExchangeRate;
import com.portket.app.domain.Holding;
import com.portket.app.repository.ExchangeRateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * USD 경유 cross-rate 기반 통화 환산 공용 서비스.
 * ReportService 에 내재하던 FX 로직을 추출하여 HoldingAllocation / PortfolioSummary /
 * GoalRebalancing 등에서도 재사용한다.
 *
 * 규약(기존 유지):
 *  - currencyPair 빌드는 Currency.buildCurrencyPair — priority 낮은 통화가 앞.
 *  - FX 미존재 시 ZERO 반환 + WARN 로그 (기존 ReportService 관례와 동일).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FxConversionService {

    private final ExchangeRateRepository exchangeRateRepository;

    /** Holding 리스트가 사용하는 통화 + USD/KRW 에 대한 오늘자 FX 맵. */
    @Transactional(readOnly = true)
    public Map<String, ExchangeRate> loadFxMapForHoldings(List<Holding> holdings) {
        Set<Currency> currencies = holdings.stream()
                .filter(h -> h.getInstrument() != null)
                .map(h -> h.getInstrument().getCurrency())
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        return loadFxMap(currencies);
    }

    /**
     * 지정된 통화 집합 + USD/KRW 에 대한 FX 맵.
     * 오늘자 rate 를 우선하고, 누락 시 최근 FALLBACK_DAYS 일 이내의 가장 최신 rate 로 대체한다.
     * 휴장일/주말·공휴일 · 수집 지연 상황에서도 환산이 ZERO 로 죽지 않도록 하기 위함.
     */
    @Transactional(readOnly = true)
    public Map<String, ExchangeRate> loadFxMap(Set<Currency> currencies) {
        Set<Currency> full = new HashSet<>(currencies);
        full.add(Currency.USD);
        full.add(Currency.KRW);

        List<String> pairs = full.stream()
                .filter(Objects::nonNull)
                .filter(c -> c != Currency.USD)
                .map(Currency.USD::buildCurrencyPair)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (pairs.isEmpty()) {
            return Map.of();
        }

        LocalDate today = LocalDate.now();
        // 최근 FALLBACK_DAYS 일 내의 모든 rate 를 rateDate DESC 로 받고, pair 별로 가장 최신 한 건씩 채운다.
        List<ExchangeRate> rows = exchangeRateRepository
                .findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(pairs, today);
        LocalDate cutoff = today.minusDays(FALLBACK_DAYS);

        Map<String, ExchangeRate> result = new HashMap<>();
        for (ExchangeRate r : rows) {
            if (r.getRateDate().isBefore(cutoff)) continue;
            result.putIfAbsent(r.getCurrencyPair(), r);
        }
        return result;
    }

    private static final int FALLBACK_DAYS = 7;

    /**
     * native 통화 금액 → KRW 환산. USD 경유 cross rate.
     * 환율 미존재 시 ZERO + WARN.
     */
    public BigDecimal toKrw(BigDecimal nativeAmount, Currency from, Map<String, ExchangeRate> fxMap) {
        if (nativeAmount == null) return BigDecimal.ZERO;
        if (from == Currency.KRW) return nativeAmount;

        BigDecimal usd;
        if (from == Currency.USD) {
            usd = nativeAmount;
        } else {
            String pair = Currency.USD.buildCurrencyPair(from);
            ExchangeRate rate = fxMap.get(pair);
            if (rate == null || rate.getClose() == null || rate.getClose().signum() == 0) {
                log.warn("Exchange rate unavailable");
                return BigDecimal.ZERO;
            }
            usd = (from.getPriority() < Currency.USD.getPriority())
                    ? nativeAmount.multiply(rate.getClose())
                    : nativeAmount.divide(rate.getClose(), 6, RoundingMode.HALF_UP);
        }

        ExchangeRate usdKrw = fxMap.get("USDKRW");
        if (usdKrw == null || usdKrw.getClose() == null || usdKrw.getClose().signum() == 0) {
            log.warn("Exchange rate unavailable");
            return BigDecimal.ZERO;
        }
        return usd.multiply(usdKrw.getClose()).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * native 통화 금액 → KRW 환산 — 결측을 값으로 구분하는 변형.
     * {@link #toKrw(BigDecimal, Currency, Map)} 와 환산 규칙은 동일하되, 환율 pair 결측
     * 또는 close null/0 이면 ZERO 가 아니라 {@code Optional.empty()} 를 반환한다.
     * Why: 리밸런싱 추천은 "0원 평가"가 드리프트를 왜곡하므로 결측을 제외 대상으로
     *      식별해야 한다. 기존 toKrw 의 ZERO+WARN 정책은 기존 소비자 호환을 위해 유지.
     * KRW→KRW 는 항상 present.
     */
    public Optional<BigDecimal> toKrwOrEmpty(BigDecimal nativeAmount, Currency from,
                                             Map<String, ExchangeRate> fxMap) {
        if (nativeAmount == null || from == null) return Optional.empty();
        if (from == Currency.KRW) return Optional.of(nativeAmount);
        Optional<BigDecimal> usd = toUsdOrEmpty(nativeAmount, from, fxMap);
        if (usd.isEmpty()) return Optional.empty();

        ExchangeRate usdKrw = fxMap.get("USDKRW");
        if (usdKrw == null || usdKrw.getClose() == null || usdKrw.getClose().signum() <= 0) {
            log.warn("Exchange rate unavailable");
            return Optional.empty();
        }
        return Optional.of(usd.get().multiply(usdKrw.getClose()).setScale(2, RoundingMode.HALF_UP));
    }

    /** 현지 통화 금액을 USD로 환산한다. 환율 결측을 실제 0과 구분한다. */
    public Optional<BigDecimal> toUsdOrEmpty(BigDecimal nativeAmount, Currency from,
                                            Map<String, ExchangeRate> fxMap) {
        if (nativeAmount == null || from == null) return Optional.empty();
        if (from == Currency.USD) return Optional.of(nativeAmount);

        String pair = Currency.USD.buildCurrencyPair(from);
        ExchangeRate rate = fxMap.get(pair);
        if (rate == null || rate.getClose() == null || rate.getClose().signum() <= 0) {
            log.warn("Exchange rate unavailable");
            return Optional.empty();
        }
        return Optional.of(from.getPriority() < Currency.USD.getPriority()
                ? nativeAmount.multiply(rate.getClose())
                : nativeAmount.divide(rate.getClose(), 6, RoundingMode.HALF_UP));
    }

    /**
     * 편의 오버로드: 환율 맵을 내부에서 조회해서 단일 금액 환산.
     * 반복 호출 시에는 loadFxMap 을 한 번만 호출해 재사용하는 것이 효율적.
     */
    @Transactional(readOnly = true)
    public BigDecimal toKrw(BigDecimal nativeAmount, Currency from) {
        Map<String, ExchangeRate> fxMap = loadFxMap(EnumSet.of(from));
        return toKrw(nativeAmount, from, fxMap);
    }
}
