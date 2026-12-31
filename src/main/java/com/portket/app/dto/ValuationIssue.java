package com.portket.app.dto;

/** A holding that cannot be included in a complete valuation. */
public record ValuationIssue(Long instrumentId, String ticker, String reason) {
}
