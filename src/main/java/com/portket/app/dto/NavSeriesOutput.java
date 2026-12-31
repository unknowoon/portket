package com.portket.app.dto;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.dto.record.NavPoint;
import com.portket.app.dto.record.NavSummary;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record NavSeriesOutput(
        String range,
        String portfolioName,
        NavInterval interval,
        String currency,
        Benchmark benchmark,
        List<NavPoint> points,
        List<NavPoint> benchmarkPoints,
        NavSummary summary
) {
}
