package com.portket.app.dto;

import com.portket.app.constant.RiskQuestion;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 투자자 성향 진단 문항·선택지 메타.
 * 프론트가 설문 UI 를 렌더링하기 위한 하드코드 응답.
 */
@Data
@AllArgsConstructor
@Builder
public class RiskQuestionSetOutput {

    private List<QuestionItem> questions;

    private int minScore;
    private int maxScore;

    @Data
    @AllArgsConstructor
    @Builder
    public static class QuestionItem {
        private RiskQuestion code;
        private String title;
        private List<Choice> choices;
    }

    @Data
    @AllArgsConstructor
    @Builder
    public static class Choice {
        private String label;
        private int score;
    }
}
