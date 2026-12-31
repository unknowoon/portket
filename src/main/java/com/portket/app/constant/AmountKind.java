package com.portket.app.constant;

/**
 * 파서가 추출한 금액 필드의 해석 단위.
 * - UNIT_PRICE: 1주 단가
 * - TOTAL_AMOUNT: 체결 총액
 * 두 단위가 모두 등장 가능해 파서가 어느 단위로 채웠는지 행 단위로 기록한다.
 */
public enum AmountKind {
    UNIT_PRICE,
    TOTAL_AMOUNT
}
