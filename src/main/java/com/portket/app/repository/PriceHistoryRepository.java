package com.portket.app.repository;

import com.portket.app.domain.PriceHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PriceHistoryRepository extends JpaRepository<PriceHistory, Long> {
    /** 실제 저장된 종가의 날짜. 메타데이터 수정 시각을 시세 시각으로 사용하지 않는다. */
    @Query("select max(p.priceDate) from PriceHistory p where p.priceDate <= :today and p.close > 0")
    Optional<LocalDate> findLatestPriceDate(@Param("today") LocalDate today);

    Optional<PriceHistory> findByInstrumentIdAndPriceDate(Long instrumentId, LocalDate priceDate);
    List<PriceHistory> findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
            Long instrumentId, LocalDate from, LocalDate to);
    Optional<PriceHistory> findTopByInstrumentIdOrderByPriceDateDesc(Long instrumentId);

    // target 날짜 이후(포함) 가장 오래된 포인트 — 기간 시작점 근사에 사용 (주말/공휴일 누락 대응)
    Optional<PriceHistory> findFirstByInstrumentIdAndPriceDateGreaterThanEqualOrderByPriceDateAsc(
            Long instrumentId, LocalDate date);

    // target 날짜 미만(<) 중 가장 최신 포인트 — 전일/직전 영업일 종가 lookup
    Optional<PriceHistory> findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(
            Long instrumentId, LocalDate date);

    // NAV 시계열용 — 여러 종목의 기간 종가를 일괄 조회 (날짜 오름차순)
    List<PriceHistory> findByInstrumentIdInAndPriceDateBetweenOrderByPriceDateAsc(
            List<Long> instrumentIds, LocalDate from, LocalDate to);

    // 백필 완비 판정용 — [start, end) 반개구간 보유 행수 (end=NY-오늘은 미완결 bar 라 제외)
    long countByInstrumentIdAndPriceDateGreaterThanEqualAndPriceDateLessThan(
            Long instrumentId, LocalDate startInclusive, LocalDate endExclusive);
}
