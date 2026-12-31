package com.portket.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
@AllArgsConstructor
public enum ErrorCode {
    // 일반 에러 (10000번대)
    NOT_FOUND(HttpStatus.NOT_FOUND, "10000", "조회 결과가 없습니다."),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "10001", "올바르지 않은 입력값 형식입니다."),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "10002", "올바르지 않은 입력값 형식입니다."),
    NOT_NULL(HttpStatus.BAD_REQUEST, "10003", "필수 입력값이 없습니다."),
    UNSUPPORTED_REPORT_TYPE(HttpStatus.BAD_REQUEST, "10004", "지원하지 않는 리포트 타입입니다."),
    
    // 사용자 관련 에러 (20000번대)
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "20000", "해당하는 회원을 찾을 수 없습니다."),
    INVALID_PASSWORD(HttpStatus.UNAUTHORIZED, "20001", "비밀번호가 잘못되었습니다."),
    USERNAME_ALREADY_EXISTS(HttpStatus.BAD_REQUEST, "20002", "이미 사용 중인 사용자 이메일입니다."),
    
    // 투자자 성향 관련 에러 (30000번대)
    INVESTOR_PROFILE_NOT_FOUND(HttpStatus.NOT_FOUND, "30000", "투자자 성향 진단 결과가 없습니다."),
    INVALID_RISK_ANSWERS(HttpStatus.BAD_REQUEST, "30001", "성향 진단 답변이 올바르지 않습니다."),

    // 목표 관련 에러 (40000번대)
    GOAL_NOT_FOUND(HttpStatus.NOT_FOUND, "40000", "설정된 목표가 없습니다."),
    INVALID_GOAL(HttpStatus.BAD_REQUEST, "40001", "목표 입력값이 올바르지 않습니다."),

    // 거래 인입 관련 에러 (40010번대)
    INGESTION_CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND, "40010", "인입 후보를 찾을 수 없습니다."),
    INGESTION_DUPLICATE(HttpStatus.CONFLICT, "40011", "이미 처리된 동일 원문입니다."),
    INGESTION_INVALID_STATUS(HttpStatus.CONFLICT, "40012", "인입 후보의 현재 상태에서는 해당 작업을 수행할 수 없습니다."),
    INGESTION_OPTIMISTIC_LOCK(HttpStatus.CONFLICT, "40013", "다른 사용자가 동일 후보를 갱신했습니다. 화면을 새로고침해 주세요."),
    INGESTION_INSTRUMENT_UNRESOLVED(HttpStatus.CONFLICT, "40014", "종목이 해석되지 않은 인입 후보는 먼저 종목을 보정해야 확정할 수 있습니다."),

    // 리밸런싱 관련 에러 (40020번대)
    REBALANCE_UNDEFINED_HOLDING(HttpStatus.BAD_REQUEST, "40020", "목표에 정의되지 않은 보유 종목이 있습니다. 목표 설정을 먼저 정비하세요."),

    // 서버 에러 (50000번대)
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "50000", "서버 내부 오류가 발생했습니다.");

    private final HttpStatus httpStatus;
    private final String customCode;
    private final String customMessage;
}
