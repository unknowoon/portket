package com.portket.app.batch.instrument;

/**
 * 수집 결과 한 줄이 계약을 벗어났을 때. 적재 스텝의 skip 대상 예외다.
 *
 * <p>건별로 건너뛰되 건너뛴 수가 한도를 넘으면 스텝을 실패시킨다. 소스 구조가 통째로
 * 바뀐 경우를 "몇 건 건너뛰고 성공"으로 넘기지 않기 위한 경계다.
 */
public class CatalogLineFormatException extends RuntimeException {

    public CatalogLineFormatException(String message) {
        super(message);
    }

    public CatalogLineFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
