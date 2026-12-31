package com.portket.app.controller;

import com.portket.app.dto.FinancialGoalInput;
import com.portket.app.dto.FinancialGoalOutput;
import com.portket.app.service.FinancialGoalService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 금전적 목표 (FinancialGoal) CRUD 엔드포인트.
 *
 * 자산 배분 목표를 다루는 {@code /api/goal} (단수형) 과는 별개 도메인이라
 * 의도적으로 복수형 {@code /api/financial-goals} 를 사용한다.
 */
@RestController
@RequestMapping("/api/financial-goals")
@RequiredArgsConstructor
public class FinancialGoalController {

    private final FinancialGoalService service;

    @GetMapping
    public ResponseEntity<List<FinancialGoalOutput>> list() {
        return ResponseEntity.ok(service.list());
    }

    @GetMapping("/{id}")
    public ResponseEntity<FinancialGoalOutput> get(@PathVariable Long id) {
        return ResponseEntity.ok(service.get(id));
    }

    @PostMapping
    public ResponseEntity<FinancialGoalOutput> create(@Valid @RequestBody FinancialGoalInput input) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(input));
    }

    @PutMapping("/{id}")
    public ResponseEntity<FinancialGoalOutput> update(@PathVariable Long id,
                                                      @Valid @RequestBody FinancialGoalInput input) {
        return ResponseEntity.ok(service.update(id, input));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
