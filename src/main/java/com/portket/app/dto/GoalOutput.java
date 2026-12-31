package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.domain.Goal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

@Data
@AllArgsConstructor
@Builder
public class GoalOutput {

    private Long userId;
    private Long portfolioId;
    private Map<AssetClass, BigDecimal> targetAllocation;
    private int horizonMonths;

    public static GoalOutput of(Goal goal, Map<AssetClass, BigDecimal> allocation) {
        return GoalOutput.builder()
                .userId(goal.getUser().getId())
                .portfolioId(goal.getPortfolio() != null ? goal.getPortfolio().getId() : null)
                .targetAllocation(allocation)
                .horizonMonths(goal.getHorizonMonths())
                .build();
    }
}
