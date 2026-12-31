package com.portket.app.dto.record;

import java.time.LocalDate;

/**
 * GET /api/prices/status 응답. 키 service/status/timestamp/endpoints 는 와이어 계약.
 * endpoints 는 고정 키 4종이라 중첩 record 로 풀어 codegen 타입을 명시한다.
 */
public record PriceStatusOutput(
        String service,
        String status,
        long timestamp,
        Endpoints endpoints,
        LocalDate latestPriceDate,
        String scope
) {
    public record Endpoints(
            String singlePrice,
            String batchPrices,
            String updateAll,
            String updateSpecific
    ) {}
}
