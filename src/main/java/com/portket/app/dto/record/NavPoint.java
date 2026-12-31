package com.portket.app.dto.record;

import java.math.BigDecimal;
import java.time.LocalDate;

public record NavPoint(
        LocalDate date,
        BigDecimal value
) {
}
