package com.portket.app.controller;

import com.portket.app.dto.PriceBackfillResult;
import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.PriceBackfillService;
import com.portket.app.service.PriceService;
import com.portket.app.service.PriceStatusService;
import com.portket.app.dto.record.PriceStatusOutput;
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
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PriceController.class)
@Import(TestSecurityConfig.class)
@DisplayName("PriceController 테스트")
class PriceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private PriceService priceService;

    @MockBean
    private PriceBackfillService priceBackfillService;

    @MockBean
    private PriceStatusService priceStatusService;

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
    @DisplayName("단일 심볼 가격 조회 성공")
    void getPrice_Success() throws Exception {
        when(priceService.getPrice("AAPL")).thenReturn(BigDecimal.valueOf(150.50));

        mockMvc.perform(get("/api/prices/{symbol}", "AAPL")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.symbol").value("AAPL"))
                .andExpect(jsonPath("$.price").value(150.50));

        verify(priceService, times(1)).getPrice("AAPL");
    }

    @Test
    @DisplayName("배치 가격 조회 성공")
    void getPrices_Success() throws Exception {
        List<String> symbols = List.of("AAPL", "GOOGL");
        Map<String, BigDecimal> prices = Map.of("AAPL", BigDecimal.valueOf(150), "GOOGL", BigDecimal.valueOf(2800));

        when(priceService.getPrices(symbols)).thenReturn(prices);

        mockMvc.perform(post("/api/prices/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(symbols))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRequested").value(2))
                .andExpect(jsonPath("$.totalFound").value(2));

        verify(priceService, times(1)).getPrices(symbols);
    }

    @Test
    @DisplayName("전체 가격 갱신 성공")
    void updateAllPrices_Success() throws Exception {
        PriceUpdateResult result = PriceUpdateResult.builder()
                .totalCount(10)
                .successCount(10)
                .failedCount(0)
                .updateTime(LocalDateTime.now())
                .failedSymbols(List.of())
                .errors(List.of())
                .build();

        when(priceService.updateAllPrices()).thenReturn(result);

        mockMvc.perform(post("/api/prices/update/all")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(10))
                .andExpect(jsonPath("$.successCount").value(10));

        verify(priceService, times(1)).updateAllPrices();
    }

    @Test
    @DisplayName("특정 종목 가격 갱신 성공")
    void updatePrices_Success() throws Exception {
        List<Long> instrumentIds = List.of(1L, 2L);
        PriceUpdateResult result = PriceUpdateResult.builder()
                .totalCount(2)
                .successCount(2)
                .failedCount(0)
                .updateTime(LocalDateTime.now())
                .failedSymbols(List.of())
                .errors(List.of())
                .build();

        when(priceService.updatePrices(instrumentIds)).thenReturn(result);

        mockMvc.perform(post("/api/prices/update")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(instrumentIds))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(2));

        verify(priceService, times(1)).updatePrices(instrumentIds);
    }

    @Test
    @DisplayName("가격 서비스 상태 조회 성공")
    void getStatus_Success() throws Exception {
        when(priceStatusService.getStatus()).thenReturn(new PriceStatusOutput(
                "Price History", "data_available", 1779980400000L, null,
                LocalDate.of(2026, 5, 29), "CATALOG_HISTORY"));
        mockMvc.perform(get("/api/prices/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("Price History"))
                .andExpect(jsonPath("$.status").value("data_available"))
                .andExpect(jsonPath("$.latestPriceDate").value("2026-05-29"))
                .andExpect(jsonPath("$.scope").value("CATALOG_HISTORY"));
    }

    @Test
    @DisplayName("US 과거 종가 백필 - fullScan/max 쿼리파라미터 전달 및 결과 반환")
    void backfill_Success() throws Exception {
        PriceBackfillResult result = PriceBackfillResult.builder()
                .totalInstruments(3)
                .succeededInstruments(3)
                .failedInstruments(0)
                .totalDaysInserted(120)
                .alreadyRunning(false)
                .fullScan(false)
                .range("1y")
                .backfillTime(LocalDateTime.now())
                .coverage(List.of())
                .build();
        when(priceBackfillService.backfillUsHistory(false, 10)).thenReturn(result);

        mockMvc.perform(post("/api/prices/backfill")
                        .param("fullScan", "false")
                        .param("max", "10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalInstruments").value(3))
                .andExpect(jsonPath("$.totalDaysInserted").value(120))
                .andExpect(jsonPath("$.success").value(true));

        verify(priceBackfillService, times(1)).backfillUsHistory(false, 10);
    }

    @Test
    @DisplayName("US 과거 종가 백필 - 파라미터 미지정 시 기본은 fullScan=true(전 US 완전 대사)")
    void backfill_Defaults() throws Exception {
        PriceBackfillResult result = PriceBackfillResult.builder()
                .fullScan(true).range("1y").coverage(List.of()).build();
        when(priceBackfillService.backfillUsHistory(true, 50)).thenReturn(result);

        mockMvc.perform(post("/api/prices/backfill")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk());

        verify(priceBackfillService, times(1)).backfillUsHistory(true, 50);
    }

    @Test
    @DisplayName("US 과거 종가 백필 - 이미 실행 중이면 409 CONFLICT")
    void backfill_AlreadyRunning_Conflict() throws Exception {
        PriceBackfillResult running = PriceBackfillResult.builder()
                .alreadyRunning(true).fullScan(true).range("1y").coverage(List.of()).build();
        when(priceBackfillService.backfillUsHistory(true, 50)).thenReturn(running);

        mockMvc.perform(post("/api/prices/backfill")
                        .param("fullScan", "true")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.alreadyRunning").value(true))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    @DisplayName("지정 종목 백필 - instrumentId 목록 전달 및 결과 반환")
    void backfillInstruments_Success() throws Exception {
        List<Long> ids = List.of(1L, 2L);
        PriceBackfillResult result = PriceBackfillResult.builder()
                .totalInstruments(2).succeededInstruments(2).failedInstruments(0)
                .range("1y").coverage(List.of()).build();
        when(priceBackfillService.backfillUsHistory(ids)).thenReturn(result);

        mockMvc.perform(post("/api/prices/backfill/instruments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(ids))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalInstruments").value(2));

        verify(priceBackfillService, times(1)).backfillUsHistory(ids);
    }

    @Test
    @DisplayName("US 과거 종가 백필 - 인증 없으면 401")
    void backfill_Unauthorized() throws Exception {
        mockMvc.perform(post("/api/prices/backfill")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());

        verify(priceBackfillService, never()).backfillUsHistory(anyBoolean(), anyInt());
    }

    @Test
    @DisplayName("가격 조회 실패 - 인증 없음")
    void getPrice_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/prices/{symbol}", "AAPL")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(priceService, never()).getPrice(anyString());
    }
}
