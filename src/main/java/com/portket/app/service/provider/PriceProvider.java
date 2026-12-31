package com.portket.app.service.provider;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * 가격 정보 제공자 인터페이스
 */
public interface PriceProvider {

    /**
     * 이 Provider가 지원하는 심볼인지 확인
     * @param symbol 심볼
     * @return 지원 여부
     */
    boolean supports(String symbol);

    /** 일부 거래소 표기는 메타데이터와 실거래 여부를 대조하는 일봉 경로만 허용한다. */
    default boolean supportsDailyClose(String symbol) {
        return supports(symbol);
    }

    /**
     * 단일 심볼의 가격 조회
     * @param symbol 심볼
     * @return 가격
     */
    BigDecimal getPrice(String symbol);

    /**
     * 여러 심볼의 가격 일괄 조회
     * @param symbols 심볼 목록
     * @return 심볼별 가격 Map
     */
    Map<String, BigDecimal> getPrices(List<String> symbols);

    /** 요청 거래일의 실제 일봉만 반환한다. 과거 종가를 지원하지 않는 제공자는 현재가로 대체하지 않는다. */
    default Map<String, DailyClose> getDailyCloses(List<String> symbols, LocalDate date, ZoneId marketZone) {
        return Map.of();
    }

    /**
     * Provider 이름
     * @return Provider 이름
     */
    String getProviderName();

    /**
     * Provider 활성화 여부
     * @return 활성화 여부
     */
    boolean isEnabled();
}
