package com.portket.app.dto.record;

import java.util.List;

/**
 * 랜딩(비로그인) 시세 띠 응답.
 *
 * @param asOf   조회 시각(epoch millis). 캐시된 응답이면 캐시가 채워진 시각이다.
 * @param quotes 조회에 성공한 심볼만. 실패한 심볼은 빠진다 — 0 이나 옛 값으로 채우지 않는다.
 */
public record PublicQuoteListOutput(
        long asOf,
        List<PublicQuoteOutput> quotes
) {
    /**
     * @param symbol    Yahoo 심볼 (^KS11 등)
     * @param label     화면 표기 (KOSPI 등)
     * @param value     현재가
     * @param changePct 직전 종가 대비 변동률(%). 직전 종가를 모르면 null.
     * @param currency  표시 통화. 모르면 null.
     */
    public record PublicQuoteOutput(
            String symbol,
            String label,
            java.math.BigDecimal value,
            java.math.BigDecimal changePct,
            String currency
    ) {}
}
