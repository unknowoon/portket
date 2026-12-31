package com.portket.app.dto;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 태그 시각 메타(color/note) PATCH 입력.
 *
 * <p>모든 필드 nullable. 전달된 필드만 갱신, null 인 필드는 기존 값 유지 (PATCH semantic).
 * 모든 필드 null 인 요청은 TagService.updateMeta 에서 거부한다.</p>
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TagMetaInput {

    @Size(max = 32, message = "color 는 최대 32자")
    private String color;

    @Size(max = 255, message = "note 는 최대 255자")
    private String note;
}
