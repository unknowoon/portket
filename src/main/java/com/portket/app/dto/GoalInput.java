package com.portket.app.dto;

import com.portket.app.constant.AssetClass;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GoalInput {

    @NotNull
    @NotEmpty
    private Map<AssetClass, BigDecimal> targetAllocation;

    @Min(1)
    private int horizonMonths;
}
