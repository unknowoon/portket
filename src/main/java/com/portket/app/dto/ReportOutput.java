package com.portket.app.dto;

import com.portket.app.domain.Report;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportOutput {
    private Long id;
    private String portfolioName;
    private String reportType;
    private String data;

    public static ReportOutput from(Report report) {
        return ReportOutput.builder()
                .id(report.getId())
                .portfolioName(report.getPortfolio() != null ? report.getPortfolio().getName() : null)
                .reportType(report.getReportType())
                .data(report.getData())
                .build();
    }
}
