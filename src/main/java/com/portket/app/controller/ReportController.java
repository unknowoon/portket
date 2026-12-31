package com.portket.app.controller;

import com.portket.app.dto.GenerateReportInput;
import com.portket.app.dto.ReportInput;
import com.portket.app.dto.ReportOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.service.ReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @PostMapping
    public ResponseEntity<Void> createReport(@Valid @RequestBody ReportInput req) {
        reportService.createReport(req);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @GetMapping
    public ResponseEntity<ListResponse<ReportOutput>> list(
            @RequestParam(required = false) String reportType) {
        return ResponseEntity.ok(reportService.listReports(reportType));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DataResponse<ReportOutput>> get(@PathVariable Long id) {
        return ResponseEntity.ok(reportService.getReport(id));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteReport(@PathVariable Long id) {
        reportService.deleteReport(id);
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @PostMapping("/generate")
    public ResponseEntity<DataResponse<ReportOutput>> generateReport(@Valid @RequestBody GenerateReportInput input) {
        return ResponseEntity.status(HttpStatus.CREATED).body(reportService.generateReport(input));
    }

    @GetMapping("/portfolio/{portfolioName}")
    public ResponseEntity<ListResponse<ReportOutput>> listByPortfolio(@PathVariable String portfolioName) {
        return ResponseEntity.ok(reportService.listReportsByPortfolio(portfolioName));
    }
}
