package com.portket.app.controller;

import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.PortfolioMemberOutput;
import com.portket.app.dto.PortfolioMetaInput;
import com.portket.app.dto.PortfolioOutput;
import com.portket.app.service.PortfolioService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/portfolios")
@RequiredArgsConstructor
public class PortfolioController {

    private final PortfolioService portfolioService;

    @PostMapping
    public ResponseEntity<Void> createPortfolio(@Valid @RequestBody PortfolioInput req) {
        portfolioService.createPortfolio(req);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    // 비중 조절
    @PutMapping
    public ResponseEntity<Void> updateWeight(@Valid @RequestBody PortfolioInput req) {
        portfolioService.updateWeight(req);
        return ResponseEntity.status(HttpStatus.OK).build();
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> deletePortfolio(@PathVariable String name) {
        portfolioService.deletePortfolio(name);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    // 시각 메타 부분 갱신 (emoji/color/riskProfile/riskScore).
    // 비중 조절(PUT)과 의미를 분리해 components 전송 강제를 회피.
    @PatchMapping("/{name}/meta")
    public ResponseEntity<Void> updateMeta(@PathVariable String name,
                                           @Valid @RequestBody PortfolioMetaInput input) {
        portfolioService.updateMeta(name, input);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<ListResponse<PortfolioOutput>> list() {
        return ResponseEntity.ok(portfolioService.listPortfolio(""));
    }

    @GetMapping("/{name}")
    public ResponseEntity<DataResponse<PortfolioOutput>> get(@PathVariable String name) {
        return ResponseEntity.ok(portfolioService.get(name));
    }

    // ── id 기반 라우팅 (이름 변경에 무관한 영속 식별자) ──

    @GetMapping("/by-id/{id}")
    public ResponseEntity<DataResponse<PortfolioOutput>> getById(@PathVariable Long id) {
        return ResponseEntity.ok(portfolioService.getById(id));
    }

    @PutMapping("/by-id/{id}")
    public ResponseEntity<Void> updateById(@PathVariable Long id,
                                           @Valid @RequestBody PortfolioInput req) {
        portfolioService.updateById(id, req);
        return ResponseEntity.ok().build();
    }

    // ── 멤버 통합 뷰 (태그 + 종목 한 리스트) ──

    @GetMapping("/{name}/members")
    public ResponseEntity<ListResponse<PortfolioMemberOutput>> getMembers(@PathVariable String name) {
        return ResponseEntity.ok(portfolioService.getMembers(name));
    }
}
