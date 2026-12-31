package com.portket.app.service;

import com.portket.app.domain.Instrument;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.provider.DailyClose;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 가격 정보 조회 및 업데이트 서비스 인터페이스
 */
public interface PriceService {

    /**
     * 단일 심볼의 현재 가격 조회
     * @param symbol 조회할 심볼 (예: "AAPL", "UPBIT:KRW-BTC")
     * @return 현재 가격
     */
    BigDecimal getPrice(String symbol);

    /**
     * 여러 심볼의 현재 가격 일괄 조회
     * @param symbols 조회할 심볼 목록
     * @return 심볼별 가격 Map
     */
    Map<String, BigDecimal> getPrices(List<String> symbols);

    /**
     * 모든 Instrument의 가격 업데이트
     * @return 업데이트 결과
     */
    PriceUpdateResult updateAllPrices();

    /**
     * 특정 Instrument들의 가격 업데이트
     * @param instrumentIds 업데이트할 Instrument ID 목록
     * @return 업데이트 결과
     */
    PriceUpdateResult updatePrices(List<Long> instrumentIds);

    /** 완료된 거래일의 실제 종가를 적재한다. 과거 재실행은 더 최신 현재가를 덮지 않는다. */
    PriceUpdateResult updateClosingPrices(List<Long> instrumentIds, LocalDate businessDate);

    /**
     * 주어진 시장에 속한 종목만 가격 업데이트.
     *
     * <p>주식은 시장별 마감 시각에 배치로 반영하므로 이 경로를 쓰지 않는다. 24시간 도는
     * 크립토·환율처럼 마감 개념이 없어 주기 갱신이 필요한 시장이 소비한다.
     *
     * @param markets 대상 시장 값 목록(예: UPBIT, FOREX)
     * @return 업데이트 결과
     */
    PriceUpdateResult updatePricesByMarkets(Collection<String> markets);

    /**
     * 과거 일별 종가 시계열을 결측 날짜에 한해 멱등 적재한다(백필 전용, additive).
     *
     * <p>Yahoo I/O 는 orchestrator 가 이 호출 전에 끝내므로 이 메서드는 트랜잭션 안에서
     * DB 쓰기만 담당한다(구현은 per-instrument {@code @Transactional}). {@code [windowStart, todayNy)}
     * 구간 보유일을 배치 1회 조회해 결측 날짜에만 upsert 하고, 보유일은 덮지 않는다(기존 보존).
     * {@code date >= todayNy} 봉은 forward 수집 담당이라 건드리지 않는다(장중 부분봉 보호).
     * 동일 뉴욕 거래일 중복은 last-wins 로 dedup 해 한 트랜잭션 내 같은 날짜 2회 upsert(UNIQUE 위반)를 막는다.</p>
     *
     * @param instrument  대상 종목
     * @param series      뉴욕 거래일 종가 시계열(오름차순, provider 결과)
     * @param windowStart 백필 하한(포함) — 보통 {@code todayNy.minusYears(1)}
     * @param todayNy     시장 인지 오늘(뉴욕) — 이 날짜 이상은 쓰지 않음
     * @return 종목별 적재 결과(신규/기존/오늘스킵 카운트 + 적재 구간)
     */
    InstrumentWriteOutcome writeHistoricalCloses(
            Instrument instrument, List<DailyClose> series, LocalDate windowStart, LocalDate todayNy);

    /**
     * writeHistoricalCloses 의 종목별 적재 결과. 별도 파일 신설 회피 위해 인터페이스 내부 co-locate.
     *
     * @param insertedDays 이번에 새로 insert 된 결측 일수
     * @param existingDays 이미 존재해 보존(덮지 않음)한 일수
     * @param todaySkipped todayNy 이상이라 보호 스킵한 일수
     * @param firstDate    이번에 적재한 구간의 시작(없으면 null)
     * @param lastDate     이번에 적재한 구간의 끝(없으면 null)
     */
    record InstrumentWriteOutcome(
            int insertedDays,
            int existingDays,
            int todaySkipped,
            LocalDate firstDate,
            LocalDate lastDate) {
    }
}
