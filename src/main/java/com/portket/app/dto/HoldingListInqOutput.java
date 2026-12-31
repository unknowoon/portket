package com.portket.app.dto;

import com.portket.app.dto.http.DataResponse;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class HoldingListInqOutput {

    private String portfolioName;
    private BigDecimal totalAmountKrw;
    private BigDecimal totalAmountUsd;
    private BigDecimal usdEvaluatedProfit;
    private BigDecimal profitRatio;
    private boolean valuationComplete;      // 모든 보유 자산의 KRW 평가가 가능한지
    private Instant priceUpdatedAt;         // 가격 기준 시점 (가장 최근 갱신된 종목 기준)

    List<HoldingListInquirySubOutput> data;

    public DataResponse<HoldingListInqOutput> toResponse() {
        return DataResponse.<HoldingListInqOutput>builder()
                .data(this)
                .inqYn(true)
                .build();
    }
}
