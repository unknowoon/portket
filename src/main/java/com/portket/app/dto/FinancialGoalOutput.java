package com.portket.app.dto;

import com.portket.app.constant.Currency;
import com.portket.app.domain.FinancialGoal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FinancialGoalOutput {
    private Long id;
    private String name;
    private String portfolioName;
    private BigDecimal targetAmount;
    private Currency currency;
    private LocalDate deadline;
    private BigDecimal monthlyPlan;

    public static FinancialGoalOutput from(FinancialGoal g) {
        return FinancialGoalOutput.builder()
                .id(g.getId())
                .name(g.getName())
                .portfolioName(g.getPortfolio() != null ? g.getPortfolio().getName() : null)
                .targetAmount(g.getTargetAmount())
                .currency(g.getCurrency())
                .deadline(g.getDeadline())
                .monthlyPlan(g.getMonthlyPlan())
                .build();
    }
}
