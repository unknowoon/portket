package com.portket.app.controller;

import com.portket.app.dto.InstrumentListInqOutput;
import com.portket.app.dto.InstrumentOutput;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.dto.http.PaginatedResponse;
import com.portket.app.service.InstrumentDetailService;
import com.portket.app.service.InstrumentService;
import com.portket.app.service.PriceHistoryService;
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

@WebMvcTest(InstrumentController.class)
@Import(TestSecurityConfig.class)
@DisplayName("InstrumentController 테스트")
class InstrumentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private InstrumentService instrumentService;

    @MockBean
    private InstrumentDetailService instrumentDetailService;

    @MockBean
    private PriceHistoryService priceHistoryService;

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
    @DisplayName("종목 목록 조회 성공")
    void list_Success() throws Exception {
        PaginatedResponse<InstrumentListInqOutput> response = PaginatedResponse.<InstrumentListInqOutput>builder()
                .page(0)
                .size(10)
                .totalPage(1)
                .totalElements(1)
                .data(List.of(InstrumentListInqOutput.builder()
                        .id(1L).name("Apple").ticker("AAPL").country("US").market("NASDAQ")
                        .currency("USD").currentPrice(BigDecimal.valueOf(150))
                        .build()))
                .build();

        when(instrumentService.list(any())).thenReturn(response);

        mockMvc.perform(get("/api/instruments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(instrumentService, times(1)).list(any());
    }

    @Test
    @DisplayName("종목 단건 조회 성공")
    void get_Success() throws Exception {
        InstrumentOutput output = InstrumentOutput.builder()
                .id(1L).name("Apple").ticker("AAPL").country("US").market("NASDAQ")
                .currency("USD").currentPrice(BigDecimal.valueOf(150))
                .build();

        when(instrumentService.get("AAPL")).thenReturn(output);

        mockMvc.perform(get("/api/instruments/{ticker}", "AAPL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticker").value("AAPL"));

        verify(instrumentService, times(1)).get("AAPL");
    }

    @Test
    @DisplayName("종목 검색 성공")
    void search_Success() throws Exception {
        ListResponse<InstrumentOutput> response = ListResponse.<InstrumentOutput>builder()
                .totalElements(1)
                .data(List.of(InstrumentOutput.builder()
                        .id(1L).name("Apple").ticker("AAPL").build()))
                .build();

        when(instrumentService.getLike("Apple")).thenReturn(response);

        mockMvc.perform(get("/api/instruments/search/{name}", "Apple")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(instrumentService, times(1)).getLike("Apple");
    }

    @Test
    @DisplayName("종목 조회 실패 - 인증 없음")
    void list_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/instruments")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(instrumentService, never()).list(any());
    }
}
