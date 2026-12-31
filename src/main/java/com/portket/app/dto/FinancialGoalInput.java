package com.portket.app.dto;

import com.portket.app.constant.Currency;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class FinancialGoalInput {

    @NotBlank
    @Size(max = 100)
    private String name;

    /** 특정 포트폴리오에 묶을 때만. null 이면 전체 자산 대상. */
    private String portfolioName;

    @NotNull
    private BigDecimal targetAmount;

    @NotNull
    private Currency currency;

    @NotNull
    private LocalDate deadline;

    /** 월 적립 계획. null 가능. */
    private BigDecimal monthlyPlan;
}
