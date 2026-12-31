package com.portket.app.service;

import com.portket.app.dto.PriceBackfillResult;

import java.util.List;

/**
 * 미국 종목 과거 일별 종가 backfill orchestrator.
 *
 * <p>Yahoo I/O 만 담당(트랜잭션 밖)하고 DB 쓰기는 {@link PriceService#writeHistoricalCloses}
 * (per-instrument 짧은 트랜잭션)에 위임한다. 인-JVM 동시가드로 중복 실행을 거절한다.</p>
 */
public interface PriceBackfillService {

    /**
     * 자동 모드: 결측 있는 US 종목을 커버리지 낮은 순으로 처리(멱등·재개형).
     *
     * @param fullScan       true 면 커버리지 무관 전 US 종목 1회 완전 대사(고비용, maxInstruments 무시).
     *                       false 면 커버리지 낮은 순 상위 maxInstruments 건만(배치 상한).
     * @param maxInstruments fullScan=false 일 때 한 번에 처리할 상한(0 이하면 기본 배치 크기).
     * @return 백필 결과 + 종목별 coverage. 이미 실행 중이면 alreadyRunning=true.
     */
    PriceBackfillResult backfillUsHistory(boolean fullScan, int maxInstruments);

    /**
     * 지정 instrument id 목록만 백필(부분 공백 수동 소급). 비-US id 는 백필하지 않고 제외 기록.
     *
     * @param instrumentIds 대상 instrument id 목록
     * @return 백필 결과 + 종목별 coverage. 이미 실행 중이면 alreadyRunning=true.
     */
    PriceBackfillResult backfillUsHistory(List<Long> instrumentIds);
}
