package com.portket.app.controller;

import com.portket.app.dto.HoldingListInqOutput;
import com.portket.app.service.HoldingAllocationService;
import com.portket.app.service.HoldingService;
import com.portket.config.TestSecurityConfig;
import com.portket.security.CustomUserDetailsService;
import com.portket.security.jwt.JwtUtil;
import com.portket.security.jwt.JwtAuthenticationFilter;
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
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(HoldingController.class)
@Import(TestSecurityConfig.class)
@DisplayName("HoldingController 테스트")
class HoldingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private HoldingService holdingService;

    @MockBean
    private HoldingAllocationService holdingAllocationService;

    @MockBean
    private JwtUtil jwtUtil;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @BeforeEach
    void setUp() {
        lenient().when(jwtUtil.getEmailFromToken("test-token")).thenReturn("testuser@example.com");
        lenient().when(jwtUtil.validateToken("test-token", "testuser@example.com")).thenReturn(true);
        lenient().when(customUserDetailsService.loadUserByUsername("testuser@example.com"))
                .thenReturn(org.springframework.security.core.userdetails.User.builder()
                        .username("testuser@example.com")
                        .password("password")
                        .authorities("ROLE_USER")
                        .build());
    }

    @Test
    @DisplayName("보유 종목 목록 조회 성공")
    void list_Success() throws Exception {
        HoldingListInqOutput output = HoldingListInqOutput.builder()
                .portfolioName("테스트 포트폴리오")
                .totalAmountKrw(BigDecimal.valueOf(1000000))
                .totalAmountUsd(BigDecimal.valueOf(750))
                .data(List.of())
                .build();

        when(holdingService.list("테스트 포트폴리오")).thenReturn(output);

        mockMvc.perform(get("/api/holdings/{name}", "테스트 포트폴리오")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.portfolioName").value("테스트 포트폴리오"));

        verify(holdingService, times(1)).list("테스트 포트폴리오");
    }

    @Test
    @DisplayName("보유 종목 목록 조회 실패 - 인증 없음")
    void list_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/holdings/{name}", "테스트 포트폴리오")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(holdingService, never()).list(anyString());
    }
}
