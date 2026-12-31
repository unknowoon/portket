package com.portket.app.constant;

/**
 * 인입 후보가 PENDING 이 아닌 상태로 빠진 사유. status 와 직교한 보조 분류.
 * - USER_REJECT: 사용자가 검수 화면에서 명시 거부 (status=REJECTED)
 * - EXPIRED: 만료 잡이 expires_at 경과 후보를 자동 전이 (status=REJECTED)
 * - INVALID: 파서가 머리표·라벨 인식 실패로 신뢰도 0.0 부여 (status=REJECTED)
 * - DUPLICATE: 의미적 중복으로 기존 거래에 흡수 (status=MERGED)
 */
public enum IngestionRejectionReason {
    USER_REJECT,
    EXPIRED,
    INVALID,
    DUPLICATE
}
