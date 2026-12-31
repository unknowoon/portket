package com.portket.app.controller;

import com.portket.app.constant.ReportType;
import com.portket.app.dto.GenerateReportInput;
import com.portket.app.dto.ReportInput;
import com.portket.app.dto.ReportOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.service.ReportService;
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

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReportController.class)
@Import({TestSecurityConfig.class, GlobalExceptionHandler.class})
@DisplayName("ReportController 테스트")
class ReportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ReportService reportService;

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
    @DisplayName("리포트 생성 성공")
    void createReport_Success() throws Exception {
        ReportInput input = ReportInput.builder()
                .portfolioName("테스트 포트폴리오")
                .reportType("MONTHLY")
                .data("{}")
                .build();

        doNothing().when(reportService).createReport(any(ReportInput.class));

        mockMvc.perform(post("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated());

        verify(reportService, times(1)).createReport(any(ReportInput.class));
    }

    @Test
    @DisplayName("리포트 목록 조회 성공")
    void list_Success() throws Exception {
        ListResponse<ReportOutput> response = ListResponse.<ReportOutput>builder()
                .totalElements(1)
                .data(List.of(ReportOutput.builder().id(1L).portfolioName("테스트").reportType("MONTHLY").build()))
                .build();

        when(reportService.listReports(null)).thenReturn(response);

        mockMvc.perform(get("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(reportService, times(1)).listReports(null);
    }

    @Test
    @DisplayName("리포트 단건 조회 성공")
    void get_Success() throws Exception {
        DataResponse<ReportOutput> response = DataResponse.<ReportOutput>builder()
                .data(ReportOutput.builder().id(1L).portfolioName("테스트").reportType("MONTHLY").build())
                .inqYn(true)
                .build();

        when(reportService.getReport(1L)).thenReturn(response);

        mockMvc.perform(get("/api/reports/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(1));

        verify(reportService, times(1)).getReport(1L);
    }

    @Test
    @DisplayName("리포트 삭제 성공")
    void deleteReport_Success() throws Exception {
        doNothing().when(reportService).deleteReport(1L);

        mockMvc.perform(delete("/api/reports/{id}", 1L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(reportService, times(1)).deleteReport(1L);
    }

    @Test
    @DisplayName("리포트 자동 생성 성공")
    void generateReport_Success() throws Exception {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.MONTHLY)
                .portfolioName("테스트 포트폴리오")
                .build();

        DataResponse<ReportOutput> response = DataResponse.<ReportOutput>builder()
                .data(ReportOutput.builder().id(1L).portfolioName("테스트 포트폴리오").reportType("MONTHLY").build())
                .inqYn(true)
                .build();

        when(reportService.generateReport(any(GenerateReportInput.class))).thenReturn(response);

        mockMvc.perform(post("/api/reports/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.portfolioName").value("테스트 포트폴리오"));

        verify(reportService, times(1)).generateReport(any(GenerateReportInput.class));
    }

    @Test
    @DisplayName("포트폴리오별 리포트 조회 성공")
    void listByPortfolio_Success() throws Exception {
        ListResponse<ReportOutput> response = ListResponse.<ReportOutput>builder()
                .totalElements(1)
                .data(List.of(ReportOutput.builder().id(1L).portfolioName("테스트").build()))
                .build();

        when(reportService.listReportsByPortfolio("테스트")).thenReturn(response);

        mockMvc.perform(get("/api/reports/portfolio/{portfolioName}", "테스트")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(reportService, times(1)).listReportsByPortfolio("테스트");
    }

    @Test
    @DisplayName("리포트 조회 실패 - 인증 없음")
    void list_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/reports")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(reportService, never()).listReports(anyString());
    }

    @Test
    @DisplayName("리포트 단건 조회 실패 - 존재하지 않는 리포트")
    void get_NotFound() throws Exception {
        when(reportService.getReport(999L))
                .thenThrow(new BizException(ErrorCode.NOT_FOUND, "리포트를 찾을 수 없습니다."));

        mockMvc.perform(get("/api/reports/{id}", 999L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("리포트를 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("리포트 삭제 실패 - 존재하지 않는 리포트")
    void deleteReport_NotFound() throws Exception {
        doThrow(new BizException(ErrorCode.NOT_FOUND, "삭제할 리포트를 찾을 수 없습니다."))
                .when(reportService).deleteReport(999L);

        mockMvc.perform(delete("/api/reports/{id}", 999L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("삭제할 리포트를 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("리포트 자동 생성 실패 - 지원하지 않는 리포트 타입")
    void generateReport_UnsupportedType() throws Exception {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.MONTHLY)
                .portfolioName("테스트 포트폴리오")
                .build();

        when(reportService.generateReport(any(GenerateReportInput.class)))
                .thenThrow(new BizException(ErrorCode.UNSUPPORTED_REPORT_TYPE, "지원하지 않는 리포트 타입입니다."));

        mockMvc.perform(post("/api/reports/generate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("지원하지 않는 리포트 타입입니다."));
    }
}
