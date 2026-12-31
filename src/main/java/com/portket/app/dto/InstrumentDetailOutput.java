package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.DividendSource;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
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
public class InstrumentDetailOutput {

    private String ticker;
    private String name;
    private String country;
    private String market;
    private String currency;
    private BigDecimal currentPrice;
    private AssetClass assetClass;
    private Sector sector;
    private Region region;

    // 보유 없음이면 null
    private HoldingSummary myHolding;

    // 사용자의 해당 종목 배당 이력 (최신순)
    private List<DividendItem> dividends;

    // price_history 기반 기간 수익률 — 보유 여부 무관. 데이터 부족 기간은 null.
    private PeriodReturns periodReturns;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class HoldingSummary {
        private BigDecimal totalQuantity;
        private BigDecimal averagePrice;
        private BigDecimal totalCost;
        private BigDecimal currentValue;
        private BigDecimal unrealizedGain;
        private BigDecimal unrealizedGainPct;        // 보유원가 0 이면 null
        private LocalDate firstBuyDate;              // 최초 BUY 거래일 (없으면 null)
        private Integer daysHeld;                    // firstBuyDate ~ today
        private BigDecimal annualizedReturnPct;      // 단리 환산 연율화 (% 소수점 둘째)
        private BigDecimal totalDividendAmount;      // 배당 수령 누적액 (단일 currency 가정)
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DividendItem {
        private LocalDate payDate;
        private BigDecimal amountPerShare;
        private BigDecimal shares;
        private BigDecimal totalAmount;
        private String currency;
        private DividendSource source;
        private String memo;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PeriodReturns {
        private BigDecimal oneMonthPct;   // 최근 30일 윈도우 수익률
        private BigDecimal threeMonthPct; // 최근 90일
        private BigDecimal oneYearPct;    // 최근 365일
    }
}
