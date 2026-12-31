package com.portket.app.controller;

import com.portket.app.constant.RiskQuestion;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.dto.InvestorProfileOutput;
import com.portket.app.dto.RiskAssessmentInput;
import com.portket.app.dto.RiskQuestionSetOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.service.RiskAssessmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/investor-profile")
@RequiredArgsConstructor
public class InvestorProfileController {

    private final RiskAssessmentService riskAssessmentService;

    @GetMapping("/questions")
    public ResponseEntity<DataResponse<RiskQuestionSetOutput>> getQuestions() {
        return ResponseEntity.ok(DataResponse.<RiskQuestionSetOutput>builder()
                .data(buildQuestionSet())
                .inqYn(true)
                .build());
    }

    @PostMapping
    public ResponseEntity<DataResponse<InvestorProfileOutput>> submit(
            @Valid @RequestBody RiskAssessmentInput input) {
        InvestorProfile profile = riskAssessmentService.assess(input.getAnswers());
        Map<RiskQuestion, Integer> answers = riskAssessmentService.parseAnswers(profile.getAnswers());
        return ResponseEntity.ok(DataResponse.<InvestorProfileOutput>builder()
                .data(InvestorProfileOutput.of(profile, answers))
                .inqYn(true)
                .build());
    }

    @GetMapping
    public ResponseEntity<DataResponse<InvestorProfileOutput>> getCurrent() {
        InvestorProfile profile = riskAssessmentService.getCurrentProfile();
        Map<RiskQuestion, Integer> answers = riskAssessmentService.parseAnswers(profile.getAnswers());
        return ResponseEntity.ok(DataResponse.<InvestorProfileOutput>builder()
                .data(InvestorProfileOutput.of(profile, answers))
                .inqYn(true)
                .build());
    }

    /** 각 문항의 보기에 점수를 부여해 투자 성향을 계산한다. */
    private RiskQuestionSetOutput buildQuestionSet() {
        List<RiskQuestionSetOutput.QuestionItem> items = List.of(
                item(RiskQuestion.AGE, "연령",
                        choice("66세 이상", 1),
                        choice("50~65세", 2),
                        choice("35~49세", 3),
                        choice("19~34세", 4)),
                item(RiskQuestion.EXPERIENCE, "투자 경험",
                        choice("투자 경험 없음", 1),
                        choice("예·적금, 국공채 위주", 2),
                        choice("주식, 펀드, ETF", 3),
                        choice("파생상품, 해외자산, 대체투자", 4)),
                item(RiskQuestion.HORIZON, "투자 가능 기간",
                        choice("1년 미만", 1),
                        choice("1~3년", 2),
                        choice("3~5년", 3),
                        choice("5년 이상", 4)),
                item(RiskQuestion.LOSS_TOLERANCE, "손실 감내 수준",
                        choice("원금 보장 필수", 1),
                        choice("-10%까지 감내 가능", 2),
                        choice("-20%까지 감내 가능", 3),
                        choice("-30% 이상도 감내 가능", 4)),
                item(RiskQuestion.ASSET_RATIO, "투자 자산 비중 (총 금융자산 대비)",
                        choice("10% 미만", 1),
                        choice("10~30%", 2),
                        choice("30~50%", 3),
                        choice("50% 이상", 4))
        );
        return RiskQuestionSetOutput.builder()
                .questions(items)
                .minScore(5)
                .maxScore(20)
                .build();
    }

    private RiskQuestionSetOutput.QuestionItem item(RiskQuestion code, String title,
                                                    RiskQuestionSetOutput.Choice... choices) {
        return RiskQuestionSetOutput.QuestionItem.builder()
                .code(code).title(title).choices(List.of(choices)).build();
    }

    private RiskQuestionSetOutput.Choice choice(String label, int score) {
        return RiskQuestionSetOutput.Choice.builder().label(label).score(score).build();
    }
}
