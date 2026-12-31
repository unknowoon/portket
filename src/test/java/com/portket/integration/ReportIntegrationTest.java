package com.portket.integration;

import com.portket.app.constant.ReportType;
import com.portket.app.domain.*;
import com.portket.app.dto.GenerateReportInput;
import com.portket.app.dto.ReportInput;
import com.portket.app.dto.ReportOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.repository.*;
import com.portket.app.service.ReportService;
import com.portket.exception.BizException;
import com.portket.util.TestDataBuilder;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("리포트 통합 테스트")
class ReportIntegrationTest {

    @Autowired private ReportService reportService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private ReportRepository reportRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private InstrumentTagRepository instrumentTagRepository;

    private User testUser;
    private Portfolio testPortfolio;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        testPortfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
    }

    @Test
    @DisplayName("리포트 생성")
    void createReport() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            ReportInput input = ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("PERFORMANCE")
                    .data("{\"totalReturn\": 15.5}")
                    .build();

            reportService.createReport(input);

            assertThat(reportRepository.findByUser(testUser)).hasSize(1);
        }
    }

    @Test
    @DisplayName("리포트 타입별 필터 조회")
    void listReports_ByType() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("PERFORMANCE").data("{}").build());
            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("ALLOCATION").data("{}").build());

            ListResponse<ReportOutput> all = reportService.listReports(null);
            assertThat(all.getData()).hasSize(2);

            ListResponse<ReportOutput> perfOnly = reportService.listReports("PERFORMANCE");
            assertThat(perfOnly.getData()).hasSize(1);
            assertThat(perfOnly.getData().get(0).getReportType()).isEqualTo("PERFORMANCE");
        }
    }

    @Test
    @DisplayName("리포트 단건 조회")
    void getReport() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("PERFORMANCE").data("{\"key\":\"value\"}").build());

            Report saved = reportRepository.findByUser(testUser).get(0);
            DataResponse<ReportOutput> response = reportService.getReport(saved.getId());

            assertThat(response.getData().getReportType()).isEqualTo("PERFORMANCE");
            assertThat(response.getData().getData()).contains("key");
        }
    }

    @Test
    @DisplayName("리포트 삭제")
    void deleteReport() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("PERFORMANCE").data("{}").build());

            Report saved = reportRepository.findByUser(testUser).get(0);
            reportService.deleteReport(saved.getId());

            assertThat(reportRepository.findByUser(testUser)).isEmpty();
        }
    }

    @Test
    @DisplayName("PERFORMANCE 리포트 자동 생성")
    void generateReport_Performance() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            Instrument inst = instrumentRepository.save(TestDataBuilder.createInstrument("AAPL", "Apple", new BigDecimal("150.00")));
            holdingRepository.save(TestDataBuilder.createHolding(testPortfolio, inst, new BigDecimal("10"), new BigDecimal("120.00")));

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.PERFORMANCE)
                    .portfolioName(testPortfolio.getName())
                    .build();

            DataResponse<ReportOutput> response = reportService.generateReport(input);

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getReportType()).isEqualTo("PERFORMANCE");
            assertThat(response.getData().getData()).contains("totalReturnRate");
            assertThat(response.getData().getData()).contains("AAPL");
        }
    }

    @Test
    @DisplayName("ALLOCATION 리포트 자동 생성")
    void generateReport_Allocation() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            Instrument inst1 = instrumentRepository.save(TestDataBuilder.createInstrument("AAPL", "Apple", new BigDecimal("150.00")));
            Instrument inst2 = instrumentRepository.save(TestDataBuilder.createInstrument("GOOGL", "Google", new BigDecimal("100.00")));
            holdingRepository.save(TestDataBuilder.createHolding(testPortfolio, inst1, new BigDecimal("10"), new BigDecimal("120.00")));
            holdingRepository.save(TestDataBuilder.createHolding(testPortfolio, inst2, new BigDecimal("5"), new BigDecimal("90.00")));

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.ALLOCATION)
                    .portfolioName(testPortfolio.getName())
                    .build();

            DataResponse<ReportOutput> response = reportService.generateReport(input);

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getReportType()).isEqualTo("ALLOCATION");
            assertThat(response.getData().getData()).contains("byCountry");
            assertThat(response.getData().getData()).contains("byInstrument");
        }
    }

    @Test
    @DisplayName("REBALANCING_HISTORY 리포트 자동 생성")
    void generateReport_RebalancingHistory() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            Instrument inst = instrumentRepository.save(TestDataBuilder.createInstrument("AAPL", "Apple", new BigDecimal("150.00")));
            holdingRepository.save(TestDataBuilder.createHolding(testPortfolio, inst, new BigDecimal("10"), new BigDecimal("120.00")));
            transactionRepository.save(TestDataBuilder.createTransaction(testUser, inst, "BUY", new BigDecimal("10"), new BigDecimal("120.00")));

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.REBALANCING_HISTORY)
                    .portfolioName(testPortfolio.getName())
                    .build();

            DataResponse<ReportOutput> response = reportService.generateReport(input);

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getReportType()).isEqualTo("REBALANCING_HISTORY");
            // 목표 비중과 현재 비중의 차이에 따른 제안을 확인한다.
            assertThat(response.getData().getData()).contains("proposals");
            assertThat(response.getData().getData()).contains("AAPL");
        }
    }

    @Test
    @DisplayName("지원하지 않는 리포트 타입으로 생성 시 예외")
    void generateReport_UnsupportedType() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.CUSTOM)
                    .portfolioName(testPortfolio.getName())
                    .build();

            assertThatThrownBy(() -> reportService.generateReport(input))
                    .isInstanceOf(BizException.class);
        }
    }

    @Test
    @DisplayName("포트폴리오별 리포트 목록 조회")
    void listReportsByPortfolio() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 리포트 2개 생성
            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("PERFORMANCE").data("{}").build());
            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("ALLOCATION").data("{}").build());

            // 다른 포트폴리오에 리포트 생성
            Portfolio otherPortfolio = portfolioRepository.save(Portfolio.builder()
                    .name("Other Portfolio").user(testUser).build());
            reportService.createReport(ReportInput.builder()
                    .portfolioName(otherPortfolio.getName())
                    .reportType("PERFORMANCE").data("{}").build());

            ListResponse<ReportOutput> result = reportService.listReportsByPortfolio(testPortfolio.getName());
            assertThat(result.getData()).hasSize(2);
            assertThat(result.getTotalElements()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("타인 리포트 조회 시 예외")
    void getReport_OtherUser_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            reportService.createReport(ReportInput.builder()
                    .portfolioName(testPortfolio.getName())
                    .reportType("PERFORMANCE").data("{}").build());

            Report saved = reportRepository.findByUser(testUser).get(0);

            User otherUser = userRepository.save(TestDataBuilder.createUser("other@example.com", "Other"));
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(otherUser);

            assertThatThrownBy(() -> reportService.getReport(saved.getId()))
                    .isInstanceOf(BizException.class);
        }
    }
}
