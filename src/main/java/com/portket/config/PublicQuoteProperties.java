package com.portket.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 랜딩(비로그인) 시세 띠에 노출할 심볼 목록.
 *
 * <p>공개 경로는 인증이 없다. 임의 심볼을 그대로 통과시키면 외부 API 호출을
 * 누구나 트리거할 수 있으므로, 여기 등록된 심볼만 조회한다.
 *
 * @param enabled 공개 시세 노출 여부. 끄면 빈 목록을 반환한다(엔드포인트는 유지).
 * @param ttlSeconds 캐시 유지 시간(초). 지연 시세로 충분한 자리다.
 * @param symbols 노출할 심볼. label 은 화면에 그대로 쓰인다.
 */
@ConfigurationProperties(prefix = "public-quotes")
public record PublicQuoteProperties(
        boolean enabled,
        long ttlSeconds,
        List<Symbol> symbols
) {
    /**
     * @param symbol Yahoo 심볼 (^KS11, ^GSPC, KRW=X 등)
     * @param label  화면 표기 (KOSPI, S&P 500 …)
     */
    public record Symbol(String symbol, String label) {}
}
