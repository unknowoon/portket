package com.portket.app.dto;

import com.portket.app.constant.RiskQuestion;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RiskAssessmentInput {

    @NotEmpty(message = "답변은 필수입니다")
    private Map<RiskQuestion, Integer> answers;
}
