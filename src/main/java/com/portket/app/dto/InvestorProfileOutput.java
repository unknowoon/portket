package com.portket.app.dto;

import com.portket.app.constant.RiskLevel;
import com.portket.app.constant.RiskQuestion;
import com.portket.app.domain.InvestorProfile;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.Map;

@Data
@AllArgsConstructor
@Builder
public class InvestorProfileOutput {

    private Long userId;
    private int totalScore;
    private RiskLevel riskLevel;
    private Map<RiskQuestion, Integer> answers;
    private Instant assessedAt;

    public static InvestorProfileOutput of(InvestorProfile profile, Map<RiskQuestion, Integer> answers) {
        return InvestorProfileOutput.builder()
                .userId(profile.getUser().getId())
                .totalScore(profile.getTotalScore())
                .riskLevel(profile.getRiskLevel())
                .answers(answers)
                .assessedAt(profile.getAssessedAt())
                .build();
    }
}
