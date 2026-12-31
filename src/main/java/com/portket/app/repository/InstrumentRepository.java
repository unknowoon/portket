package com.portket.app.repository;

import com.portket.app.domain.Instrument;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InstrumentRepository extends JpaRepository<Instrument, Long> {
    Optional<Instrument> findByName(String name);
    Optional<Instrument> findByTicker(String ticker);
    Optional<Instrument> findByMarketAndTicker(String market, String ticker);
    List<Instrument> findByNameContainingIgnoreCaseOrTickerContainingIgnoreCase(String name, String ticker);

    /**
     * 미국 종목(NASDAQ/NYSE/AMEX)을 윈도우 커버리지(거래일 COUNT) 오름차순으로 선별한다.
     * COUNT 는 후보를 버리는 필터가 아니라 "가장 빈 종목 먼저" 우선순위 신호다(백필 배치 재개형).
     * 채워진 종목은 다음 호출에서 COUNT 가 올라 뒤로 밀린다 → 멱등이라 반복 호출 안전.
     */
    @Query("""
            SELECT i FROM Instrument i
            WHERE UPPER(i.market) IN ('NASDAQ', 'NYSE', 'AMEX')
            ORDER BY (SELECT COUNT(p) FROM PriceHistory p
                        WHERE p.instrument = i
                          AND p.priceDate >= :windowStart
                          AND p.priceDate <  :today) ASC
            """)
    List<Instrument> findUsInstrumentsByCoverageAsc(
            @Param("windowStart") LocalDate windowStart,
            @Param("today") LocalDate today,
            Pageable pageable);

    /** fullScan 용 — 커버리지 무관 전 US 종목(산재 결측까지 1회 완전 대사). */
    @Query("SELECT i FROM Instrument i WHERE UPPER(i.market) IN ('NASDAQ', 'NYSE', 'AMEX')")
    List<Instrument> findAllUsInstruments();

    /** 시장 목록에 속한 전 종목. 크립토·환율처럼 대상이 적은 주기 갱신이 소비한다. */
    List<Instrument> findByMarketIn(Collection<String> markets);

    /**
     * 시장 목록에 속한 종목을 id 오름차순으로 {@code afterId} 다음부터 한 페이지 읽는다.
     *
     * <p>OFFSET 이 아니라 마지막 id 를 이어받는 방식이다. 종가 반영 잡은 페이지마다 커밋하며
     * 같은 테이블을 갱신하는데, OFFSET 페이징은 그 사이 정렬 키가 흔들리면 행을 건너뛰거나
     * 두 번 읽는다. id 는 갱신 대상이 아니라 흔들리지 않는다.
     */
    @Query("SELECT i FROM Instrument i WHERE i.market IN :markets AND i.id > :afterId ORDER BY i.id ASC")
    List<Instrument> findByMarketInAfterId(
            @Param("markets") Collection<String> markets,
            @Param("afterId") Long afterId,
            Pageable pageable);
}
