package com.portket.app.dto;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 리밸런싱 추천 요청.
 * 추천 기준 금액은 사용자가 입력하지 않는다 — 해당 포트폴리오의 holdings × currentPrice 합산값을
 * 서버가 자동 계산한다. 리밸런싱은 그 포트폴리오 안의 자산을 목표 비중에 맞게 재배분하는 것이며,
 * 외부 자본 입력 같은 포트폴리오 외 변수는 받지 않는다.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RebalancingInput {

    @NotNull(message = "포트폴리오 ID는 필수입니다")
    private Long portfolioId;
}
