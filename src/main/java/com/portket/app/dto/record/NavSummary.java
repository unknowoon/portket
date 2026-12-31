package com.portket.app.dto.record;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NavSummary(
        BigDecimal totalReturnPct,
        BigDecimal annualizedReturnPct,
        BigDecimal volatilityPct,
        BigDecimal maxDrawdownPct,
        BigDecimal sharpeRatio,
        BigDecimal alphaVsBenchmarkPct
) {
}
