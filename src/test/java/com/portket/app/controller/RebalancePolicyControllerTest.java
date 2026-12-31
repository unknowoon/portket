package com.portket.app.controller;

import com.portket.app.dto.RebalancePolicyInput;
import com.portket.app.dto.RebalancePolicyOutput;
import com.portket.app.service.RebalancePolicyService;
import com.portket.config.TestSecurityConfig;
import com.portket.exception.GlobalExceptionHandler;
import com.portket.security.CustomUserDetailsService;
import com.portket.security.jwt.JwtUtil;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(RebalancePolicyController.class)
@Import({TestSecurityConfig.class, GlobalExceptionHandler.class})
@DisplayName("RebalancePolicyController 테스트")
class RebalancePolicyControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private RebalancePolicyService service;
    @MockBean private JwtUtil jwtUtil;
    @MockBean private JwtAuthenticationFilter jwtAuthenticationFilter;
    @MockBean private CustomUserDetailsService customUserDetailsService;

    @BeforeEach
    void setUp() {
        lenient().when(jwtUtil.getEmailFromToken("test-token")).thenReturn("testuser@example.com");
        lenient().when(jwtUtil.validateToken("test-token", "testuser@example.com")).thenReturn(true);
        lenient().when(customUserDetailsService.loadUserByUsername("testuser@example.com"))
                .thenReturn(org.springframework.security.core.userdetails.User.builder()
                        .username("testuser@example.com").password("password")
                        .authorities("ROLE_USER").build());
    }

    @Test
    @DisplayName("정책 GET — 미설정 포트폴리오는 isDefault=true 응답")
    void get_DefaultsWhenNoPolicy() throws Exception {
        when(service.get(7L)).thenReturn(RebalancePolicyOutput.defaults(7L));

        mockMvc.perform(get("/api/portfolios/by-id/{id}/rebalance-policy", 7L)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.portfolioId").value(7))
                .andExpect(jsonPath("$.targetBand").value(5.0))
                .andExpect(jsonPath("$.driftThreshold").value(25.0))
                .andExpect(jsonPath("$.default").value(true));
    }

    @Test
    @DisplayName("정책 PUT — upsert 결과 반환")
    void upsert_Success() throws Exception {
        RebalancePolicyInput input = RebalancePolicyInput.builder()
                .targetBand(new BigDecimal("3.5"))
                .driftThreshold(new BigDecimal("8.0"))
                .build();
        RebalancePolicyOutput out = RebalancePolicyOutput.builder()
                .portfolioId(7L)
                .targetBand(new BigDecimal("3.5"))
                .driftThreshold(new BigDecimal("8.0"))
                .isDefault(false).build();
        when(service.upsert(eq(7L), any(RebalancePolicyInput.class))).thenReturn(out);

        mockMvc.perform(put("/api/portfolios/by-id/{id}/rebalance-policy", 7L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targetBand").value(3.5))
                .andExpect(jsonPath("$.default").value(false));
    }

    @Test
    @DisplayName("정책 PUT 실패 — targetBand 가 0 이하면 400")
    void upsert_InvalidBand_BadRequest() throws Exception {
        RebalancePolicyInput input = RebalancePolicyInput.builder()
                .targetBand(BigDecimal.ZERO)  // @DecimalMin(0.01) 위반
                .build();

        mockMvc.perform(put("/api/portfolios/by-id/{id}/rebalance-policy", 7L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isBadRequest());

        verify(service, never()).upsert(anyLong(), any());
    }
}
