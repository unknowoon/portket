package com.portket.app.controller;

import com.portket.app.dto.RebalancePolicyInput;
import com.portket.app.dto.RebalancePolicyOutput;
import com.portket.app.service.RebalancePolicyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 리밸런싱 정책 — Portfolio 1:1 sub-resource.
 * GET 시 정책 행이 없는 포트폴리오는 기본값(band=5, drift=10) 응답.
 * PUT 은 upsert.
 */
@RestController
@RequestMapping("/api/portfolios/by-id/{portfolioId}/rebalance-policy")
@RequiredArgsConstructor
public class RebalancePolicyController {

    private final RebalancePolicyService service;

    @GetMapping
    public ResponseEntity<RebalancePolicyOutput> get(@PathVariable Long portfolioId) {
        return ResponseEntity.ok(service.get(portfolioId));
    }

    @PutMapping
    public ResponseEntity<RebalancePolicyOutput> upsert(@PathVariable Long portfolioId,
                                                         @Valid @RequestBody RebalancePolicyInput input) {
        return ResponseEntity.ok(service.upsert(portfolioId, input));
    }
}
