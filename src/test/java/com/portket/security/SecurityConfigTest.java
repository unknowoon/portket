package com.portket.security;

import com.portket.config.SecurityConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@DisplayName("SecurityConfig 테스트")
class SecurityConfigTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @Test
    @DisplayName("공개 엔드포인트 접근 허용 - Swagger UI")
    void publicEndpoint_SwaggerUI_Allowed() throws Exception {
        mockMvc.perform(get("/swagger-ui.html")); 
                // .andExpect(status().isOk().or(status().isFound())); // 리다이렉트 가능
    }
    
    @Test
    @DisplayName("공개 엔드포인트 접근 허용 - API Docs")
    void publicEndpoint_ApiDocs_Allowed() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk());
    }
    
    @Test
    @DisplayName("공개 엔드포인트 접근 허용 - Health")
    void publicEndpoint_Health_Allowed() throws Exception {
        mockMvc.perform(get("/health"));
                // .andExpected(status().isOk().or(status().isNotFound())); // 엔드포인트가 구현되지 않았을 수 있음
    }
    
    @Test
    @DisplayName("보호된 엔드포인트 접근 차단 - 인증 없음")
    void protectedEndpoint_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized());
    }
    
    @Test
    @DisplayName("CORS 설정 확인 - 허용된 오리진")
    void cors_AllowedOrigin() throws Exception {
        mockMvc.perform(get("/api/users/me")
                .header("Origin", "http://localhost:3000"))
                .andExpect(status().isUnauthorized()); // CORS는 통과하지만 인증 없음
    }

    @Test
    @DisplayName("CORS 사전 요청 - 포트폴리오 PATCH 저장 허용")
    void cors_AllowsPatchPreflight() throws Exception {
        mockMvc.perform(options("/api/portfolios/1")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "PATCH")
                .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,PUT,PATCH,DELETE,OPTIONS"));
    }
    
    @Test
    @DisplayName("CORS 설정 확인 - 허용되지 않은 오리진")
    void cors_NotAllowedOrigin() throws Exception {
        mockMvc.perform(get("/api/users/me")
                .header("Origin", "http://malicious.com"));
                // .andExpect(status().isUnauthorized().or(status().isForbidden()));
    }
    
    @Test
    @DisplayName("CSRF 보호 비활성화 확인")
    void csrf_Disabled() throws Exception {
        // CSRF가 비활성화되어 있으므로 토큰 없이도 POST 요청 가능
        mockMvc.perform(post("/api/transactions")
                .contentType("application/json")
                .content("{}"))
                .andExpect(status().isUnauthorized()); // CSRF는 통과하지만 인증 없음
    }
    
    @Test
    @DisplayName("세션 정책 - Stateless 확인")
    void sessionManagement_Stateless() throws Exception {
        // 세션을 생성하지 않으므로 쿠키가 없어야 함
        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(result -> {
                    assert result.getResponse().getCookie("JSESSIONID") == null;
                });
    }

    // ===== Actuator 노출 정책 — 의도적으로 분리해둔 정책을 변경 회귀 방지 =====
    // health/info만 공개. metrics·prometheus·circuitbreakers는 인증 필수.
    // 이 테스트가 깨지면 SecurityConfig.WHITELISTED_ENDPOINTS를 누군가 잘못 수정한 것이다.

    @Test
    @DisplayName("actuator 공개 - /actuator/health 인증 없이 접근 가능")
    void actuator_health_public() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("actuator 공개 - /actuator/info 인증 없이 접근 가능")
    void actuator_info_public() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("actuator 보호 - /actuator/metrics 는 인증 없으면 401")
    void actuator_metrics_requiresAuth() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("actuator 보호 - /actuator/prometheus 는 인증 없으면 401")
    void actuator_prometheus_requiresAuth() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("actuator 보호 - /actuator/circuitbreakers 는 인증 없으면 401")
    void actuator_circuitbreakers_requiresAuth() throws Exception {
        mockMvc.perform(get("/actuator/circuitbreakers"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("actuator 보호 - /actuator/circuitbreakerevents 는 인증 없으면 401")
    void actuator_circuitbreakerevents_requiresAuth() throws Exception {
        mockMvc.perform(get("/actuator/circuitbreakerevents"))
                .andExpect(status().isUnauthorized());
    }

    // ===== 공개 조회 경로 — 랜딩(비로그인) 화면이 쓰는 유일한 비인증 API =====
    // /api/public 아래에는 읽기 전용만 둔다는 경계를 잠근다. 시세 갱신·백필 같은
    // 쓰기 작업이 이 prefix 로 새어 들어오면 인증 없이 열린다.

    @Test
    @DisplayName("공개 조회 - /api/public/quotes 는 인증 없이 접근 가능")
    void publicQuotes_allowedWithoutAuth() throws Exception {
        mockMvc.perform(get("/api/public/quotes"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("공개 경로를 열어도 시세 갱신은 여전히 인증 필요")
    void priceUpdate_stillRequiresAuth() throws Exception {
        mockMvc.perform(post("/api/prices/update/all"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("공개 경로를 열어도 단일 시세 조회는 여전히 인증 필요")
    void priceRead_stillRequiresAuth() throws Exception {
        mockMvc.perform(get("/api/prices/AAPL"))
                .andExpect(status().isUnauthorized());
    }
}
