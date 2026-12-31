package com.portket.app.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 미국 과거 종가 backfill 결과 + 종목별 coverage.
 *
 * <p>형제 DTO {@code PriceUpdateResult} 관례를 따라 record 가 아닌 {@code @Getter @Builder} 클래스로 둔다
 * ({@code isSuccess()} 가 JSON {@code success} 로 직렬화되는 와이어 일관성). 실패·부분결측·비-US 제외는
 * 상단 카운트 + {@code coverage[].error}/{@code fetchFailed}/{@code nullSkipped} 로 드러낸다(silent success 금지).</p>
 */
@Getter
@Builder
public class PriceBackfillResult {

    /** 백필 시도 대상 종목 수(비-US 제외분 포함). */
    private int totalInstruments;
    /** Yahoo fetch 성공 + 시계열 비어있지 않은 종목 수(야후 제공량 기준 — 절대치 임계 없음). */
    private int succeededInstruments;
    /** Yahoo 실패/빈 시계열/쓰기 실패로 처리 못 한 종목 수. */
    private int failedInstruments;
    /** 비-US 로 제외된 지정-id 수. */
    private int skippedNonUs;
    /** fullScan 에서 창 내 커버리지가 이미 완전해 Yahoo 미호출로 건너뛴 종목 수. */
    private int skippedComplete;
    /** 신규 insert 총 행수(전 종목 합). */
    private int totalDaysInserted;
    /** 동시 실행으로 거절됐는지(인-JVM 가드). true 면 엔드포인트가 409 로 매핑. */
    private boolean alreadyRunning;
    /** 이번 호출 스코프(true=전 US 완전 대사). */
    private boolean fullScan;
    /** 사용한 range("1y"). */
    private String range;
    private LocalDateTime backfillTime;
    private List<SymbolCoverage> coverage;

    public boolean isSuccess() {
        return failedInstruments == 0 && !alreadyRunning;
    }

    /**
     * 종목별 백필 커버리지. 부분결측·실패·제외 사유를 종목 단위로 노출한다.
     *
     * @param instrumentId 종목 id
     * @param symbol       야후 심볼(미국은 ticker 직결)
     * @param market       시장 라벨
     * @param rawPoints    Yahoo 후보 거래일 수(fetch 실패 시 0)
     * @param nullSkipped  종가 null 로 건너뛴 일수
     * @param insertedDays 이번에 새로 insert 된 일수
     * @param existingDays 이미 존재해 보존(덮지 않음)한 일수
     * @param todaySkipped NY-오늘 이후로 보호 스킵한 일수
     * @param firstDate    적재 구간 시작(nullable)
     * @param lastDate     적재 구간 끝(nullable)
     * @param fetchFailed  Yahoo 호출 예외 여부
     * @param error        실패/제외 사유(nullable, 예: "비-US market: KOSPI")
     */
    public record SymbolCoverage(
            Long instrumentId,
            String symbol,
            String market,
            int rawPoints,
            int nullSkipped,
            int insertedDays,
            int existingDays,
            int todaySkipped,
            LocalDate firstDate,
            LocalDate lastDate,
            boolean fetchFailed,
            String error
    ) {
    }
}
