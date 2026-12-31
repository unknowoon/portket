package com.portket.app.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PriceHistoryOutput {

    private String ticker;
    private LocalDate from;
    private LocalDate to;
    private List<Point> points;
    private BigDecimal startClose;
    private BigDecimal endClose;
    private BigDecimal returnPct;  // 기간 수익률 (%), 데이터 부족 시 null

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Point {
        private LocalDate date;
        private BigDecimal close;
    }
}
