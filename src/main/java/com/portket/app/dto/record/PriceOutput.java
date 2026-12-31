package com.portket.app.dto.record;

import java.math.BigDecimal;

/**
 * GET /api/prices/{symbol} 응답. 키 symbol/price/timestamp 는 와이어 계약.
 * price 는 서비스 반환 BigDecimal 그대로 — 직렬화 형태 보존(테스트 jsonPath $.price).
 */
public record PriceOutput(String symbol, BigDecimal price, long timestamp) {}
