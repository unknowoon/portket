package com.portket.app.controller;

import com.portket.app.constant.TransactionType;
import com.portket.app.dto.TransactionInput;
import com.portket.app.dto.TransactionListInquiryInput;
import com.portket.app.dto.TransactionListInquiryOutput;
import com.portket.app.dto.http.PaginatedResponse;
import com.portket.app.service.TransactionService;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.portket.security.jwt.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import jakarta.servlet.http.Cookie;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("TransactionController 테스트")
class TransactionControllerTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @Autowired
    private ObjectMapper objectMapper;
    
    @MockBean
    private TransactionService transactionService;
    
    @MockBean
    private JwtUtil jwtUtil;
    
    @MockBean
    private com.portket.security.CustomUserDetailsService customUserDetailsService;
    
    @BeforeEach
    void setUp() {
        // Mock JWT authentication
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
    @DisplayName("거래 생성 성공")
    void createTransaction_Success() throws Exception {
        // given
        TransactionInput input = TransactionInput.builder()
                .portfolioName("Test Portfolio")
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .price(new BigDecimal("150.00"))
                .amount(new BigDecimal("1500.00"))
                .transactionDate(LocalDate.now())
                .build();
        
        doNothing().when(transactionService).save(any(TransactionInput.class));
        
        // when & then
        mockMvc.perform(post("/api/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(input))
                .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated());
        
        verify(transactionService, times(1)).save(any(TransactionInput.class));
    }
    
    @Test
    @DisplayName("거래 생성 실패 - 유효성 검증 실패")
    void createTransaction_ValidationFail() throws Exception {
        // given
        TransactionInput input = TransactionInput.builder()
                .portfolioName("Test Portfolio")
                .ticker("AAPL")
                .transactionType(null) // 필수 값 누락
                .quantity(new BigDecimal("-10")) // 음수
                .transactionDate(LocalDate.now().plusDays(1)) // 미래 날짜
                .build();
        
        // when & then
        mockMvc.perform(post("/api/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(input))
                .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
        
        verify(transactionService, never()).save(any());
    }
    
    @Test
    @DisplayName("거래 목록 조회 성공")
    void listTransactions_Success() throws Exception {
        // given
        PaginatedResponse<TransactionListInquiryOutput> response = PaginatedResponse.<TransactionListInquiryOutput>builder()
                .page(1)
                .totalPage(1)
                .data(Collections.emptyList())
                .build();
        
        when(transactionService.list(any(TransactionListInquiryInput.class))).thenReturn(response);
        
        // when & then
        mockMvc.perform(get("/api/transactions")
                .param("page", "1")
                .param("size", "10")
                .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalPage").value(1))
                .andExpect(jsonPath("$.data").isArray());
        
        verify(transactionService, times(1)).list(any(TransactionListInquiryInput.class));
    }
    
    @Test
    @DisplayName("거래 생성 실패 - 인증 없음")
    void createTransaction_Unauthorized() throws Exception {
        // given
        TransactionInput input = TransactionInput.builder()
                .portfolioName("Test Portfolio")
                .ticker("AAPL")
                .transactionType(TransactionType.BUY)
                .quantity(new BigDecimal("10"))
                .amount(new BigDecimal("1500.00"))
                .transactionDate(LocalDate.now())
                .build();
        
        // when & then
        mockMvc.perform(post("/api/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(input)))
                .andDo(print())
                .andExpect(status().isUnauthorized());
        
        verify(transactionService, never()).save(any());
    }
}