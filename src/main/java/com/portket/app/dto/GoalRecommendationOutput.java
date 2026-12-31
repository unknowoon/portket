package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.RiskLevel;
import com.portket.app.service.GoalService;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Map;

@Data
@AllArgsConstructor
@Builder
public class GoalRecommendationOutput {

    private RiskLevel riskLevel;
    /** 추천 배분표의 성향 척도(1~5). 요청에 riskScore 를 준 경우 그 값이 그대로 돌아온다. */
    private int riskScore;
    private Map<AssetClass, BigDecimal> targetAllocation;
    private int horizonMonths;

    public static GoalRecommendationOutput of(GoalService.Recommendation r) {
        return GoalRecommendationOutput.builder()
                .riskLevel(r.riskLevel())
                .riskScore(r.riskScore())
                .targetAllocation(r.targetAllocation())
                .horizonMonths(r.horizonMonths())
                .build();
    }
}
