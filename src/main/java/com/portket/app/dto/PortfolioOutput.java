package com.portket.app.dto;

import com.portket.app.constant.PortfolioRiskProfile;
import lombok.*;

import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class PortfolioOutput {

    private Long id;
    private String name;
    private List<Component> components;

    // 시각 메타. 미설정 시 모두 null — 프론트가 기본값 폴백.
    private String emoji;
    private String color;
    private PortfolioRiskProfile riskProfile;
    private Integer riskScore;
}
