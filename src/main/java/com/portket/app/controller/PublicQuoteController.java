package com.portket.app.controller;

import com.portket.app.dto.record.PublicQuoteListOutput;
import com.portket.app.service.PublicQuoteService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 비인증 공개 조회.
 *
 * <p>이 경로만 SecurityConfig 화이트리스트에 올라 있다. 쓰기 작업을 여기에 두지 않는다 —
 * 시세 갱신·백필 같은 작업은 인증이 필요한 {@code /api/prices} 에 그대로 남는다.
 */
@RestController
@RequestMapping("/api/public")
@RequiredArgsConstructor
@Tag(name = "공개 조회", description = "로그인 없이 접근 가능한 읽기 전용 API")
public class PublicQuoteController {

    private final PublicQuoteService publicQuoteService;

    @Operation(summary = "랜딩 시세 띠 조회",
            description = "설정에 등록된 지수·환율의 현재가와 전일 대비 변동률. 인증이 필요 없다.")
    @GetMapping("/quotes")
    public ResponseEntity<PublicQuoteListOutput> quotes() {
        return ResponseEntity.ok(publicQuoteService.quotes());
    }
}
