package com.portket.app.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TagOutput {
    private String name;
    // 시각 메타. 미설정 시 null — 프론트가 기본값 폴백.
    private String color;
    private String note;
}
