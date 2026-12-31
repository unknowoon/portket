package com.portket.app.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.*;

import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString
public class TagInput {
    @NotBlank(message = "태그 이름은 필수입니다")
    private String name;
    private List<String> instruments;
}
