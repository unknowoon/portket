package com.portket.app.dto;

import com.portket.app.constant.ReportType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GenerateReportInput {
    @NotNull(message = "리포트 타입은 필수입니다")
    private ReportType reportType;

    @NotBlank(message = "포트폴리오 이름은 필수입니다")
    private String portfolioName;
}
