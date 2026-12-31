package com.portket.app.dto;

import com.portket.app.constant.ComponentType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.*;

import java.math.BigDecimal;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class PortfolioComponentRequest {

    // 티커/태그 이름
    @NotBlank(message = "컴포넌트 이름은 필수입니다")
    private String name;

    // 컴포넌트 타입
    @NotNull(message = "컴포넌트 타입은 필수입니다")
    private ComponentType componentType;

    // 비중
    @NotNull(message = "비중은 필수입니다")
    @DecimalMin(value = "0", inclusive = false, message = "비중은 0보다 커야 합니다")
    private BigDecimal weight;
}
