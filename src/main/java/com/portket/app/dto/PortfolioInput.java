package com.portket.app.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class PortfolioInput {

    // 포트폴리오 이름
    @NotBlank(message = "포트폴리오 이름은 필수입니다")
    private String name;

    // 구성
    @NotNull(message = "구성 목록은 필수입니다")
    @Valid
    List<PortfolioComponentRequest> components;
}
