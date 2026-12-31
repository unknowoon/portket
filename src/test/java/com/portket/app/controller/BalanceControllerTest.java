package com.portket.app.controller;

import com.portket.app.constant.TransactionType;
import com.portket.app.dto.BalanceListInquiryOutput;
import com.portket.app.dto.BalanceSaveInput;
import com.portket.app.service.BalanceService;
import com.portket.config.TestSecurityConfig;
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
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(BalanceController.class)
@Import(TestSecurityConfig.class)
@DisplayName("BalanceController 테스트")
class BalanceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private BalanceService balanceService;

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
    @DisplayName("잔고 목록 조회 성공")
    void list_Success() throws Exception {
        BalanceListInquiryOutput output = BalanceListInquiryOutput.builder()
                .totalAmountKrw(BigDecimal.valueOf(1000000))
                .totalAmountUsd(BigDecimal.valueOf(750))
                .data(List.of())
                .build();

        when(balanceService.list(any())).thenReturn(output);

        mockMvc.perform(get("/api/balances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalAmountKrw").value(1000000));

        verify(balanceService, times(1)).list(any());
    }

    @Test
    @DisplayName("잔고 저장 성공")
    void createBalance_Success() throws Exception {
        BalanceSaveInput input = BalanceSaveInput.builder()
                .transactionType(TransactionType.BUY)
                .ticker("AAPL")
                .quantity(BigDecimal.valueOf(10))
                .averagePrice(BigDecimal.valueOf(150))
                .build();

        doNothing().when(balanceService).create(any(BalanceSaveInput.class));

        mockMvc.perform(post("/api/balances")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated());

        verify(balanceService, times(1)).create(any(BalanceSaveInput.class));
    }

    @Test
    @DisplayName("잔고 조회 실패 - 인증 없음")
    void list_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/balances")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(balanceService, never()).list(any());
    }
}
