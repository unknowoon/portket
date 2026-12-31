package com.portket.exception;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 사용자가 입력을 바로잡을 수 있도록 승인된 거래 정보만 조합한다. */
public final class PortfolioInputException extends IllegalArgumentException {
    private PortfolioInputException(String reason) {
        super(reason);
    }

    public static PortfolioInputException invalidTotalWeight() {
        return new PortfolioInputException("Total weight must be 100");
    }

    public static PortfolioInputException insufficientQuantity(
            LocalDate date, String ticker, BigDecimal held, BigDecimal requested) {
        String symbol = ticker != null && ticker.matches("[A-Za-z0-9._=^:-]{1,32}") ? ticker : "종목";
        return new PortfolioInputException(date + " " + symbol
                + ": 보유 수량 부족: 보유 " + held.toPlainString() + ", 매도 요청 " + requested.toPlainString());
    }
}
