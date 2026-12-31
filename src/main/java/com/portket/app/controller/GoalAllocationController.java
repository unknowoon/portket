package com.portket.app.controller;

import com.portket.app.dto.GoalRebalancingOutput;
import com.portket.app.service.GoalRebalancingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 사용자 활성 Goal 의 목표 자산군 배분 대비 현재 보유 분포 분석.
 * 포트폴리오가 아닌 사용자(Goal) 단위 도메인이므로 별도 컨트롤러로 분리한다.
 */
@RestController
@RequestMapping("/api/goals/current/allocation")
@RequiredArgsConstructor
public class GoalAllocationController {

    private final GoalRebalancingService goalRebalancingService;

    /** 자산군별 목표 vs 현재 편차 분석 결과 (read-only). */
    @GetMapping
    public ResponseEntity<GoalRebalancingOutput> analyze() {
        return ResponseEntity.ok(goalRebalancingService.analyze());
    }

    /** 분석 결과에 따라 5%p 이상 편차가 있으면 REBALANCING_SIGNAL 알림을 발행한다. */
    @PostMapping("/alerts")
    public ResponseEntity<GoalRebalancingOutput> alert() {
        return ResponseEntity.ok(goalRebalancingService.analyzeAndNotify());
    }
}
