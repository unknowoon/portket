package com.portket.app.controller;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.constant.NavRange;
import com.portket.app.dto.NavSeriesOutput;
import com.portket.app.dto.PortfolioSummaryOutput;
import com.portket.app.service.NavSeriesService;
import com.portket.app.service.PortfolioSummaryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/portfolio-summary")
@RequiredArgsConstructor
public class PortfolioSummaryController {

    private final PortfolioSummaryService portfolioSummaryService;
    private final NavSeriesService navSeriesService;

    @GetMapping
    public ResponseEntity<PortfolioSummaryOutput> summary() {
        return ResponseEntity.ok(portfolioSummaryService.summarize());
    }

    @GetMapping("/nav-series")
    public ResponseEntity<NavSeriesOutput> navSeries(
            @RequestParam(defaultValue = "1Y") NavRange range,
            @RequestParam(required = false) String portfolioName,
            @RequestParam(defaultValue = "KOSPI") Benchmark benchmark,
            @RequestParam(defaultValue = "DAILY") NavInterval interval
    ) {
        return ResponseEntity.ok(
                navSeriesService.getSeries(range, portfolioName, benchmark, interval));
    }
}
