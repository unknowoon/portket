package com.portket.app.dto;

import com.portket.app.constant.ComponentType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/** kind는 TAG 또는 INSTRUMENT다. ref는 종류에 따라 태그 이름 또는 종목 코드를 담는다. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PortfolioMemberOutput {

    private ComponentType kind;   // TAG | INSTRUMENT
    private String ref;           // tag name 또는 instrument ticker
    private BigDecimal weight;
}
