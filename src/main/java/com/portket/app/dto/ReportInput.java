package com.portket.app.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReportInput {
    @NotBlank(message = "포트폴리오 이름은 필수입니다")
    private String portfolioName;
    @NotBlank(message = "리포트 타입은 필수입니다")
    private String reportType;
    private String data;
}
