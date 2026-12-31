package com.portket.app.dto;

import com.portket.app.constant.PortfolioRiskProfile;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 포트폴리오 시각 메타(emoji/color/riskProfile/riskScore) PATCH 입력.
 *
 * <p>모든 필드는 nullable. 전달된 필드만 갱신되고 null 인 필드는 기존 값 유지 (PATCH semantic).
 * 모든 필드 null 인 요청은 컨트롤러 레이어에서 거부한다 (PortfolioService.updateMeta).</p>
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioMetaInput {

    @Size(max = 8, message = "emoji 는 최대 8자")
    private String emoji;

    @Size(max = 32, message = "color 는 최대 32자")
    private String color;

    private PortfolioRiskProfile riskProfile;

    @Min(value = 0, message = "riskScore 는 0 이상")
    @Max(value = 100, message = "riskScore 는 100 이하")
    private Integer riskScore;
}
