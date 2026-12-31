package com.portket.app.controller;

import com.portket.app.dto.RebalanceProposalOutput;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.service.RebalanceProposalService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 리밸런싱 추천 스냅샷.
 *
 * <p>컬렉션은 포트폴리오 종속 (POST/GET /api/portfolios/{portfolioId}/rebalance-proposals).
 * 단건 조회는 proposal id 가 전역 unique 이므로 nested 하지 않는다.</p>
 */
@RestController
@RequiredArgsConstructor
public class RebalanceProposalController {

    private final RebalanceProposalService service;

    @PostMapping("/api/portfolios/{portfolioId}/rebalance-proposals")
    public ResponseEntity<RebalanceProposalOutput> create(@PathVariable Long portfolioId) {
        RebalancingInput input = RebalancingInput.builder().portfolioId(portfolioId).build();
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(input));
    }

    @GetMapping("/api/portfolios/{portfolioId}/rebalance-proposals")
    public ResponseEntity<List<RebalanceProposalOutput>> list(@PathVariable Long portfolioId) {
        return ResponseEntity.ok(service.list(portfolioId));
    }

    @GetMapping("/api/rebalance-proposals/{id}")
    public ResponseEntity<RebalanceProposalOutput> get(@PathVariable Long id) {
        return ResponseEntity.ok(service.get(id));
    }
}
