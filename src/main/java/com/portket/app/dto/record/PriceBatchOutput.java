package com.portket.app.dto.record;

import java.math.BigDecimal;
import java.util.Map;

/**
 * POST /api/prices/batch 응답. 키 prices/timestamp/totalRequested/totalFound 는 와이어 계약.
 * prices 는 심볼→가격 맵 — 동적 키라 Map&lt;String,BigDecimal&gt; 유지(codegen 은 typed map 으로 표현).
 */
public record PriceBatchOutput(
        Map<String, BigDecimal> prices,
        long timestamp,
        int totalRequested,
        int totalFound
) {}
