package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class HoldingListInquirySubOutput {

    private String name;                    // 자산 이름
    private String ticker;                  // 자산 티커
    private String country;                 // 거래국
    private String market;                  // 시장
    private Currency currency;              // 통화
    private AssetClass assetClass;          // 자산군 (STOCK/BOND/CASH/...) — 클라이언트 필터용
    private BigDecimal currentPrice;        // 종가
    private BigDecimal dailyChangePct;      // 당일 변동률 (price_history 의 직전 영업일 종가 대비), 데이터 없으면 null
    private BigDecimal ytdReturnPct;        // 연초 대비 수익률 (해당 연도 첫 가격 포인트 대비), 데이터 없으면 null
    private BigDecimal quantity;            // 수량
    private BigDecimal averagePrice;        // 평단
    private BigDecimal weight;              // 비중
    private BigDecimal totalAmount;         // 평가금액
    private BigDecimal evaluatedAmountUsd;  // USD환산평가금액
    private BigDecimal evaluatedAmountKrw;  // KRW환산평가금액
    private BigDecimal profitRatio;          // 수익률
    private BigDecimal profitAmount;        // 수익금액
    private Instant priceUpdatedAt;         // 가격 갱신 시점
    private boolean priceAvailable;         // 가격 데이터 존재 여부
    private boolean valuationComplete;      // KRW 평가 가능 여부 (수량 0은 평가 완료)
    private String valuationReason;         // NO_PRICE / NO_FX, 평가 가능하면 null
}
