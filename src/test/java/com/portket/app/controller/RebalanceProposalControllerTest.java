package com.portket.app.controller;

import com.portket.app.constant.ComponentType;
import com.portket.app.dto.RebalanceProposalOutput;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.dto.RebalancingOutput;
import com.portket.app.service.RebalanceProposalService;
import com.portket.config.TestSecurityConfig;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.exception.GlobalExceptionHandler;
import com.portket.security.CustomUserDetailsService;
import com.portket.security.jwt.JwtUtil;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(RebalanceProposalController.class)
@Import({TestSecurityConfig.class, GlobalExceptionHandler.class})
@DisplayName("RebalanceProposalController 테스트")
class RebalanceProposalControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private RebalanceProposalService service;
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

    private RebalanceProposalOutput sample(Long id) {
        return RebalanceProposalOutput.builder()
                .id(id)
                .portfolioId(1L)
                .portfolioName("Test")
                .totalInvestmentAmount(new BigDecimal("1000000"))
                .totalCost(new BigDecimal("100"))
                .items(List.of())
                .createdAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("제안 생성 — POST /api/portfolios/{portfolioId}/rebalance-proposals → 201 + path 의 portfolioId 가 서비스로 전달")
    void create_Success() throws Exception {
        when(service.create(any(RebalancingInput.class))).thenReturn(sample(99L));

        mockMvc.perform(post("/api/portfolios/{portfolioId}/rebalance-proposals", 1L)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(99));

        ArgumentCaptor<RebalancingInput> captor = ArgumentCaptor.forClass(RebalancingInput.class);
        verify(service).create(captor.capture());
        assertThat(captor.getValue().getPortfolioId()).isEqualTo(1L);
    }

    @Test
    @DisplayName("제안 목록 — GET /api/portfolios/{portfolioId}/rebalance-proposals 로 조회")
    void list_Success() throws Exception {
        when(service.list(1L)).thenReturn(List.of(sample(2L), sample(1L)));

        mockMvc.perform(get("/api/portfolios/{portfolioId}/rebalance-proposals", 1L)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[1].id").value(1));
    }

    @Test
    @DisplayName("제안 단건 조회 — id 는 전역 unique 라 nested 하지 않는다. 본인 소유 아니면 404")
    void get_NotFound() throws Exception {
        when(service.get(404L))
                .thenThrow(new BizException(ErrorCode.NOT_FOUND, "리밸런싱 제안을 찾을 수 없습니다."));

        mockMvc.perform(get("/api/rebalance-proposals/{id}", 404L)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("리밸런싱 제안을 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("응답 직렬화 — 감사 필드(appliedTauAbs, overallAction, amountCurrency, targetsRenormalized)가 JSON 응답에 포함된다")
    void create_Response_IncludesAuditFields() throws Exception {
        RebalanceProposalOutput sampleWithAudit = RebalanceProposalOutput.builder()
                .id(1L)
                .portfolioId(1L)
                .portfolioName("Test")
                .totalInvestmentAmount(new BigDecimal("1000000"))
                .totalCost(new BigDecimal("100"))
                .items(List.of())
                .createdAt(Instant.now())
                .appliedTauAbs(new BigDecimal("5.00"))
                .appliedTauRel(new BigDecimal("25.00"))
                .overallAction("REBALANCE")
                .breaches(List.of("STOCK"))
                .assetClassItems(List.of())
                .asOf(Instant.now())
                .amountCurrency("KRW")
                .targetsRenormalized(false)
                .unpricedInstruments(List.of())
                .componentItems(List.of(RebalancingOutput.ComponentItem.builder()
                        .kind(ComponentType.TAG).name("장기투자").targetWeight(new BigDecimal("50"))
                        .currentWeight(new BigDecimal("70")).breached(true).overlapping(true).priced(true).build()))
                .tradePlanAvailable(false)
                .tradePlanUnavailableReason("종목별 목표가 필요합니다.")
                .build();
        when(service.create(any(RebalancingInput.class))).thenReturn(sampleWithAudit);

        mockMvc.perform(post("/api/portfolios/{portfolioId}/rebalance-proposals", 1L)
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.appliedTauAbs").value(5.00))
                .andExpect(jsonPath("$.overallAction").value("REBALANCE"))
                .andExpect(jsonPath("$.amountCurrency").value("KRW"))
                .andExpect(jsonPath("$.targetsRenormalized").value(false))
                .andExpect(jsonPath("$.componentItems[0].kind").value("TAG"))
                .andExpect(jsonPath("$.componentItems[0].overlapping").value(true))
                .andExpect(jsonPath("$.tradePlanAvailable").value(false))
                .andExpect(jsonPath("$.tradePlanUnavailableReason").value("종목별 목표가 필요합니다."));
    }
}
