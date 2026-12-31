package com.portket.app.service;

/**
 * collector(외부 Python 프로세스) 가 적재한 staging(instrument_inbox) 행을
 * instruments 테이블로 반영하는 머지 서비스.
 *
 * <p>멱등성: 같은 staging 입력으로 두 번 호출해도 instruments 행 수는 한 번만 늘어난다.
 * 머지된 inbox 행은 merged_at 이 채워져 다음 호출에서는 다시 잡히지 않는다.
 */
public interface InstrumentInboxMergeService {

    /**
     * 미머지 inbox 행을 instruments 로 머지한다.
     *
     * @return 본 호출에서 스캔/생성/스킵된 행 수.
     */
    MergeResult merge();

    /**
     * 머지 결과 집계.
     *
     * @param inboxScanned        본 호출에서 스캔한 미머지 inbox 행 수
     * @param instrumentsCreated  새로 instruments 에 추가한 행 수
     * @param instrumentsExisting (시장, 단축코드) 기준으로 이미 존재해 스킵한 inbox 행 수
     */
    record MergeResult(int inboxScanned, int instrumentsCreated, int instrumentsExisting) {}
}
