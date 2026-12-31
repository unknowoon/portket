package com.portket.app.repository;

import com.portket.app.domain.ExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, Long> {
    Optional<ExchangeRate> findByCurrencyPairAndRateDate(String currencyPair, LocalDate rateDate);
    List<ExchangeRate> findByCurrencyPairInAndRateDate(Collection<String> currencyPairs, LocalDate rateDate);

    // 누락일 fallback — 지정 날짜 이하(<=) 중 가장 최신 rate. 휴장일/주말 대응.
    List<ExchangeRate> findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(
            Collection<String> currencyPairs, LocalDate asOf);
}
