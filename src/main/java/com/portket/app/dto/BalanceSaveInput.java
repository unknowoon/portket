package com.portket.app.dto;

import com.portket.app.constant.TransactionType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BalanceSaveInput {

    // 거래구분
    @NotNull(message = "거래 구분은 필수입니다")
    private TransactionType transactionType;
    // 종목코드
    @NotBlank(message = "종목코드는 필수입니다")
    private String ticker;
    // 수량
    @NotNull(message = "수량은 필수입니다")
    @DecimalMin(value = "0.01", message = "수량은 0보다 커야 합니다")
    private BigDecimal quantity;
    // 평단
    @NotNull(message = "평균단가는 필수입니다")
    @DecimalMin(value = "0", inclusive = true, message = "평균단가는 0 이상이어야 합니다")
    private BigDecimal averagePrice;
}
