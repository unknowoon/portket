package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.ExchangeRate;
import com.portket.app.repository.ExchangeRateRepository;
import com.portket.app.service.provider.ExchangeRatePriceProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Currency enum 전체에 대해 USD 기준 쌍을 수집해 exchange_rates 에 일별 UPSERT.
 * FxConversionService 가 이 테이블을 단일 소스로 사용한다.
 *
 * 기존 PriceUpdateScheduler.updateExchangeRatesDaily 는 priceService.updateAllPrices 만 돌려
 * Instrument.current_price 만 갱신했을 뿐 exchange_rates 에는 쓰지 않던 단절 상태를 해소한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExchangeRateService {

    private final ExchangeRatePriceProvider exchangeRatePriceProvider;
    private final ExchangeRateRepository exchangeRateRepository;

    @Transactional
    public Result collectDaily() {
        return collectDaily(LocalDate.now(ZoneId.of("Asia/Seoul")));
    }

    /** The live provider cannot supply a historical observation. Never relabel the latest rate. */
    @Transactional
    public Result collectDaily(LocalDate businessDate) {
        if (!LocalDate.now(ZoneId.of("Asia/Seoul")).equals(businessDate)) {
            throw new IllegalArgumentException("지정일 환율은 날짜가 검증된 과거 자료로만 복구할 수 있습니다");
        }
        if (!exchangeRatePriceProvider.isEnabled()) {
            log.info("Exchange rate provider disabled — skip daily collection");
            return new Result(0, 0, List.of());
        }

        List<String> pairs = buildPairs();
        Map<String, BigDecimal> fetched;
        try {
            fetched = exchangeRatePriceProvider.getPrices(pairs);
        } catch (Exception e) {
            log.error("Exchange rate lookup failed");
            return new Result(pairs.size(), 0, List.copyOf(pairs));
        }

        int saved = 0;
        List<String> failed = new ArrayList<>();
        for (String pair : pairs) {
            BigDecimal close = fetched.get(pair);
            if (close == null) {
                failed.add(pair);
                continue;
            }
            ExchangeRate row = exchangeRateRepository.findByCurrencyPairAndRateDate(pair, businessDate)
                    .orElseGet(() -> ExchangeRate.builder()
                            .currencyPair(pair)
                            .rateDate(businessDate)
                            .close(close)
                            .build());
            // close 필드 업데이트 (open/high/low/volume 은 provider 가 주지 않으므로 그대로)
            row.updateClose(close);
            exchangeRateRepository.save(row);
            saved++;
        }
        log.info("Exchange rate collection: {}/{} saved for {}, failed={}", saved, pairs.size(), businessDate, failed);
        return new Result(pairs.size(), saved, failed);
    }

    /** Currency.values() 와 USD 의 모든 쌍 (USDUSD 제외). FxConversionService 가 요구하는 key 규약과 정렬 일치. */
    private static List<String> buildPairs() {
        List<String> pairs = new ArrayList<>();
        for (Currency c : Currency.values()) {
            if (c == Currency.USD) continue;
            String pair = Currency.USD.buildCurrencyPair(c);
            if (pair != null) pairs.add(pair);
        }
        return pairs;
    }

    public record Result(int total, int saved, List<String> failed) {}
}
