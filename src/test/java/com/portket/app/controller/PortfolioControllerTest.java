package com.portket.app.controller;

import com.portket.app.constant.ComponentType;
import com.portket.app.constant.PortfolioRiskProfile;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.PortfolioMemberOutput;
import com.portket.app.dto.PortfolioMetaInput;
import com.portket.app.dto.PortfolioOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.service.PortfolioService;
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

@WebMvcTest(PortfolioController.class)
@Import({TestSecurityConfig.class, GlobalExceptionHandler.class})
@DisplayName("PortfolioController 테스트")
class PortfolioControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private PortfolioService portfolioService;

    @MockBean
    private JwtUtil jwtUtil;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    private PortfolioInput portfolioInput;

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

        portfolioInput = PortfolioInput.builder()
                .name("테스트 포트폴리오")
                .components(List.of(
                        PortfolioComponentRequest.builder()
                                .name("AAPL")
                                .componentType(ComponentType.INSTRUMENT)
                                .weight(BigDecimal.valueOf(50))
                                .build()
                ))
                .build();
    }

    @Test
    @DisplayName("포트폴리오 생성 성공")
    void createPortfolio_Success() throws Exception {
        doNothing().when(portfolioService).createPortfolio(any(PortfolioInput.class));

        mockMvc.perform(post("/api/portfolios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(portfolioInput))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated());

        verify(portfolioService, times(1)).createPortfolio(any(PortfolioInput.class));
    }

    @Test
    @DisplayName("포트폴리오 비중 수정 성공")
    void updateWeight_Success() throws Exception {
        doNothing().when(portfolioService).updateWeight(any(PortfolioInput.class));

        mockMvc.perform(put("/api/portfolios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(portfolioInput))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk());

        verify(portfolioService, times(1)).updateWeight(any(PortfolioInput.class));
    }

    @Test
    @DisplayName("포트폴리오 삭제 성공")
    void deletePortfolio_Success() throws Exception {
        doNothing().when(portfolioService).deletePortfolio("테스트");

        mockMvc.perform(delete("/api/portfolios/{name}", "테스트")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(portfolioService, times(1)).deletePortfolio("테스트");
    }

    @Test
    @DisplayName("포트폴리오 목록 조회 성공")
    void list_Success() throws Exception {
        ListResponse<PortfolioOutput> response = ListResponse.<PortfolioOutput>builder()
                .totalElements(1)
                .data(List.of(PortfolioOutput.builder().id(1L).name("테스트").build()))
                .build();

        when(portfolioService.listPortfolio("")).thenReturn(response);

        mockMvc.perform(get("/api/portfolios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(portfolioService, times(1)).listPortfolio("");
    }

    @Test
    @DisplayName("포트폴리오 상세 조회 성공")
    void get_Success() throws Exception {
        DataResponse<PortfolioOutput> response = DataResponse.<PortfolioOutput>builder()
                .data(PortfolioOutput.builder().id(1L).name("테스트").build())
                .inqYn(true)
                .build();

        when(portfolioService.get("테스트")).thenReturn(response);

        mockMvc.perform(get("/api/portfolios/{name}", "테스트")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("테스트"));

        verify(portfolioService, times(1)).get("테스트");
    }

    @Test
    @DisplayName("포트폴리오 조회 실패 - 인증 없음")
    void list_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/portfolios")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(portfolioService, never()).listPortfolio(anyString());
    }

    @Test
    @DisplayName("포트폴리오 상세 조회 실패 - 존재하지 않는 포트폴리오")
    void get_NotFound() throws Exception {
        when(portfolioService.get("없는포트폴리오"))
                .thenThrow(new BizException(ErrorCode.NOT_FOUND, "포트폴리오를 찾을 수 없습니다."));

        mockMvc.perform(get("/api/portfolios/{name}", "없는포트폴리오")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("포트폴리오를 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("포트폴리오 삭제 실패 - 존재하지 않는 포트폴리오")
    void deletePortfolio_NotFound() throws Exception {
        doThrow(new BizException(ErrorCode.NOT_FOUND, "삭제할 포트폴리오를 찾을 수 없습니다."))
                .when(portfolioService).deletePortfolio("없는포트폴리오");

        mockMvc.perform(delete("/api/portfolios/{name}", "없는포트폴리오")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("삭제할 포트폴리오를 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("거래가 남은 포트폴리오 삭제는 사유와 함께 400 반환")
    void deletePortfolio_WithTransactions_ReturnsBadRequest() throws Exception {
        String reason = "거래 내역이 남아 있는 포트폴리오는 삭제할 수 없습니다.";
        doThrow(new BizException(ErrorCode.INVALID_REQUEST, reason))
                .when(portfolioService).deletePortfolio("거래 보존");

        mockMvc.perform(delete("/api/portfolios/{name}", "거래 보존")
                        .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(reason));
    }

    @Test
    @DisplayName("시각 메타 갱신 성공 - PATCH /{name}/meta")
    void updateMeta_Success() throws Exception {
        PortfolioMetaInput input = PortfolioMetaInput.builder()
                .emoji("🍅")
                .color("red")
                .riskProfile(PortfolioRiskProfile.GROWTH)
                .riskScore(70)
                .build();
        doNothing().when(portfolioService).updateMeta(eq("테스트"), any(PortfolioMetaInput.class));

        mockMvc.perform(patch("/api/portfolios/{name}/meta", "테스트")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(portfolioService, times(1)).updateMeta(eq("테스트"), any(PortfolioMetaInput.class));
    }

    @Test
    @DisplayName("id 기반 단건 조회 성공 - GET /by-id/{id}")
    void getById_Success() throws Exception {
        DataResponse<PortfolioOutput> response = DataResponse.<PortfolioOutput>builder()
                .data(PortfolioOutput.builder().id(42L).name("By Id").build())
                .inqYn(true).build();
        when(portfolioService.getById(42L)).thenReturn(response);

        mockMvc.perform(get("/api/portfolios/by-id/{id}", 42L)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(42))
                .andExpect(jsonPath("$.data.name").value("By Id"));

        verify(portfolioService, times(1)).getById(42L);
    }

    @Test
    @DisplayName("id 기반 갱신 성공 - PUT /by-id/{id}")
    void updateById_Success() throws Exception {
        doNothing().when(portfolioService).updateById(eq(42L), any(PortfolioInput.class));

        mockMvc.perform(put("/api/portfolios/by-id/{id}", 42L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(portfolioInput))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk());

        verify(portfolioService, times(1)).updateById(eq(42L), any(PortfolioInput.class));
    }

    @Test
    @DisplayName("멤버 통합 뷰 - GET /{name}/members")
    void getMembers_Success() throws Exception {
        ListResponse<PortfolioMemberOutput> response = ListResponse.<PortfolioMemberOutput>builder()
                .totalElements(2)
                .data(List.of(
                        PortfolioMemberOutput.builder().kind(ComponentType.TAG)
                                .ref("기술주").weight(BigDecimal.valueOf(40)).build(),
                        PortfolioMemberOutput.builder().kind(ComponentType.INSTRUMENT)
                                .ref("AAPL").weight(BigDecimal.valueOf(60)).build()
                ))
                .build();
        when(portfolioService.getMembers("Mixed")).thenReturn(response);

        mockMvc.perform(get("/api/portfolios/{name}/members", "Mixed")
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.data[0].kind").value("TAG"))
                .andExpect(jsonPath("$.data[0].ref").value("기술주"))
                .andExpect(jsonPath("$.data[1].kind").value("INSTRUMENT"))
                .andExpect(jsonPath("$.data[1].ref").value("AAPL"));

        verify(portfolioService, times(1)).getMembers("Mixed");
    }

    @Test
    @DisplayName("시각 메타 갱신 실패 - riskScore 범위 초과")
    void updateMeta_RiskScoreOutOfRange() throws Exception {
        PortfolioMetaInput input = PortfolioMetaInput.builder()
                .riskScore(150)  // @Max(100) 위반
                .build();

        mockMvc.perform(patch("/api/portfolios/{name}/meta", "테스트")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isBadRequest());

        verify(portfolioService, never()).updateMeta(anyString(), any(PortfolioMetaInput.class));
    }

    @Test
    @DisplayName("포트폴리오 생성 실패 - 잘못된 입력")
    void createPortfolio_InvalidInput() throws Exception {
        doThrow(new BizException(ErrorCode.INVALID_INPUT, "포트폴리오 이름은 필수입니다."))
                .when(portfolioService).createPortfolio(any(PortfolioInput.class));

        mockMvc.perform(post("/api/portfolios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(portfolioInput))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("포트폴리오 이름은 필수입니다."));
    }
}
