package com.portket.app.controller;

import com.portket.app.domain.Goal;
import com.portket.app.dto.GoalInput;
import com.portket.app.dto.GoalOutput;
import com.portket.app.dto.GoalRecommendationOutput;
import com.portket.app.service.GoalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/goal")
@RequiredArgsConstructor
public class GoalController {

    private final GoalService goalService;

    @GetMapping
    public ResponseEntity<GoalOutput> get() {
        Goal goal = goalService.getCurrentGoal();
        return ResponseEntity.ok(GoalOutput.of(goal, goalService.parseAllocation(goal.getTargetAllocation())));
    }

    @PostMapping
    public ResponseEntity<GoalOutput> upsert(@Valid @RequestBody GoalInput input) {
        Goal goal = goalService.upsert(input.getTargetAllocation(), input.getHorizonMonths());
        return ResponseEntity.ok(GoalOutput.of(goal, goalService.parseAllocation(goal.getTargetAllocation())));
    }

    /**
     * 추천 자산 배분.
     *
     * <p>{@code riskScore}(1~5)를 주면 그 성향으로 추천한다. 가입 직후 온보딩처럼
     * 성향 진단을 아직 마치지 않은 시점에 쓴다. 생략하면 저장된 진단 결과를 따르며,
     * 진단이 없으면 404(INVESTOR_PROFILE_NOT_FOUND)다.
     */
    @Operation(summary = "추천 자산 배분 조회",
            description = "riskScore(1~5)를 주면 해당 성향으로, 생략하면 저장된 성향 진단 결과로 추천한다.")
    @GetMapping("/recommendation")
    public ResponseEntity<GoalRecommendationOutput> recommendation(
            @Parameter(description = "성향 척도 1~5. 생략 시 저장된 진단 결과 사용", example = "3")
            @RequestParam(required = false) Integer riskScore) {
        GoalService.Recommendation recommendation = (riskScore == null)
                ? goalService.recommend()
                : goalService.recommend(riskScore);
        return ResponseEntity.ok(GoalRecommendationOutput.of(recommendation));
    }
}
