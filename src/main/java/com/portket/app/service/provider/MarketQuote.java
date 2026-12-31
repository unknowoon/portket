package com.portket.app.service.provider;

import java.math.BigDecimal;

/**
 * 현재가 + 직전 종가 한 쌍.
 *
 * <p>{@code getPrice} 는 현재가만 돌려주는데, 시세 띠는 변동률을 함께 보여야 의미가
 * 산다. 같은 Yahoo 응답의 {@code meta} 에 둘 다 들어 있으므로 한 번의 호출로 받는다.
 *
 * @param symbol        조회에 쓴 심볼(YAHOO: 접두사를 벗긴 값)
 * @param price         현재가. null 이 아니다.
 * @param previousClose 직전 종가. 없으면 null — 변동률을 계산하지 않는다.
 * @param currency      표시 통화. Yahoo 가 주지 않으면 null.
 */
public record MarketQuote(
        String symbol,
        BigDecimal price,
        BigDecimal previousClose,
        String currency
) {
    /**
     * 직전 종가 대비 변동률(%). 직전 종가가 없거나 0이면 null.
     * 0 으로 채우면 "변동 없음"과 구분되지 않는다.
     */
    public BigDecimal changePct() {
        if (previousClose == null || previousClose.signum() == 0 || price == null) {
            return null;
        }
        return price.subtract(previousClose)
                .divide(previousClose, 6, java.math.RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(100))
                .setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
