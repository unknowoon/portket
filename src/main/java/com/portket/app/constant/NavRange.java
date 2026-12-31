package com.portket.app.constant;

import java.time.LocalDate;
import java.util.Optional;

public enum NavRange {

    THREE_M("3M") {
        @Override public LocalDate startDate(LocalDate today, LocalDate firstTxDate) {
            return today.minusMonths(3);
        }
    },
    SIX_M("6M") {
        @Override public LocalDate startDate(LocalDate today, LocalDate firstTxDate) {
            return today.minusMonths(6);
        }
    },
    ONE_Y("1Y") {
        @Override public LocalDate startDate(LocalDate today, LocalDate firstTxDate) {
            return today.minusYears(1);
        }
    },
    TWO_Y("2Y") {
        @Override public LocalDate startDate(LocalDate today, LocalDate firstTxDate) {
            return today.minusYears(2);
        }
    },
    ALL("ALL") {
        @Override public LocalDate startDate(LocalDate today, LocalDate firstTxDate) {
            return firstTxDate != null ? firstTxDate : today;
        }
    };

    private final String code;

    NavRange(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public abstract LocalDate startDate(LocalDate today, LocalDate firstTxDate);

    public static Optional<NavRange> fromCode(String input) {
        if (input == null) return Optional.empty();
        for (NavRange r : values()) {
            if (r.code.equalsIgnoreCase(input)) return Optional.of(r);
        }
        return Optional.empty();
    }
}
