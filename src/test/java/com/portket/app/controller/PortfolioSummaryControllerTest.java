package com.portket.app.controller;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.constant.NavRange;
import com.portket.app.dto.NavSeriesOutput;
import com.portket.app.dto.record.NavSummary;
import com.portket.app.service.NavSeriesService;
import com.portket.app.service.PortfolioSummaryService;
import com.portket.config.TestSecurityConfig;
import com.portket.config.WebMvcConfig;
import com.portket.security.CustomUserDetailsService;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.portket.security.jwt.JwtUtil;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PortfolioSummaryController.class)
@Import({TestSecurityConfig.class, WebMvcConfig.class})
@DisplayName("PortfolioSummaryController nav-series 테스트")
class PortfolioSummaryControllerTest {

    @Autowired private MockMvc mockMvc;

    @MockBean private PortfolioSummaryService portfolioSummaryService;
    @MockBean private NavSeriesService navSeriesService;
    @MockBean private JwtUtil jwtUtil;
    @MockBean private JwtAuthenticationFilter jwtAuthenticationFilter;
    @MockBean private CustomUserDetailsService customUserDetailsService;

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
    @DisplayName("nav-series 기본값 호출 성공 — range=1Y, benchmark=KOSPI, interval=DAILY")
    void navSeries_defaults_ok() throws Exception {
        NavSeriesOutput stub = new NavSeriesOutput(
                "1Y", null, NavInterval.DAILY, "KRW", Benchmark.KOSPI,
                List.of(), List.of(),
                new NavSummary(BigDecimal.ZERO, BigDecimal.ZERO, null, BigDecimal.ZERO, null, null));
        when(navSeriesService.getSeries(any(NavRange.class), any(), any(Benchmark.class), any(NavInterval.class)))
                .thenReturn(stub);

        mockMvc.perform(get("/api/portfolio-summary/nav-series")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.range").value("1Y"))
                .andExpect(jsonPath("$.currency").value("KRW"))
                .andExpect(jsonPath("$.benchmark").value("KOSPI"));

        verify(navSeriesService, times(1))
                .getSeries(NavRange.ONE_Y, null, Benchmark.KOSPI, NavInterval.DAILY);
    }

    @Test
    @DisplayName("잘못된 range=10Y → 400")
    void navSeries_invalidRange() throws Exception {
        mockMvc.perform(get("/api/portfolio-summary/nav-series")
                        .param("range", "10Y")
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isBadRequest());

        verify(navSeriesService, never()).getSeries(any(), any(), any(), any());
    }

    @Test
    @DisplayName("잘못된 benchmark=NIKKEI → 400")
    void navSeries_invalidBenchmark() throws Exception {
        mockMvc.perform(get("/api/portfolio-summary/nav-series")
                        .param("benchmark", "NIKKEI")
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isBadRequest());

        verify(navSeriesService, never()).getSeries(any(), any(), any(), any());
    }

    @Test
    @DisplayName("잘못된 interval=HOURLY → 400")
    void navSeries_invalidInterval() throws Exception {
        mockMvc.perform(get("/api/portfolio-summary/nav-series")
                        .param("interval", "HOURLY")
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isBadRequest());

        verify(navSeriesService, never()).getSeries(any(), any(), any(), any());
    }

    @Test
    @DisplayName("인증 없음 → 401")
    void navSeries_unauthorized() throws Exception {
        mockMvc.perform(get("/api/portfolio-summary/nav-series"))
                .andExpect(status().isUnauthorized());

        verify(navSeriesService, never()).getSeries(any(), any(), any(), any());
    }
}
