package com.portket.app.constant;

/**
 * 인입 본문이 도달한 채널.
 * 같은 본문이 SMS·KAKAO·PUSH 로 동시 수신될 수 있으므로 멱등 키(user_id, raw_hash) 에서는 제외한다.
 * MANUAL_PASTE 는 DTO 미지정 시 안전망(검수자 직접 입력 가정).
 */
public enum IngestionSourceChannel {
    SMS,
    KAKAO_ALIMTALK,
    PUSH,
    MANUAL_PASTE
}
