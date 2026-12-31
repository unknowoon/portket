package com.portket.integration;

import com.portket.app.constant.ReportType;
import com.portket.app.domain.*;
import com.portket.app.dto.GenerateReportInput;
import com.portket.app.dto.ReportOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.repository.*;
import com.portket.app.service.ReportService;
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
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("리포트 생성 — 두 종목 보유 예시")
class ReportGenerateReproTest {

    @Autowired private ReportService reportService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;

    private User testUser;
    private Portfolio testPortfolio;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());

        // 같은 원금을 투자한 두 종목의 평가액이 변하면 목표 비중과 현재 비중이 달라진다.
        testPortfolio = Portfolio.builder()
                .name("Test Portfolio")
                .user(testUser)
                .build();
        testPortfolio = portfolioRepository.save(testPortfolio);

        Instrument aapl = instrumentRepository.save(
                TestDataBuilder.createInstrument("AAPL", "Apple Inc", new BigDecimal("12")));
        Instrument msft = instrumentRepository.save(
                TestDataBuilder.createInstrument("MSFT", "Microsoft Corp", new BigDecimal("18")));

        // PortfolioInstrument 추가 (50/50)
        PortfolioInstrument pi1 = TestDataBuilder.createPortfolioInstrument(testPortfolio, aapl, new BigDecimal("50"));
        PortfolioInstrument pi2 = TestDataBuilder.createPortfolioInstrument(testPortfolio, msft, new BigDecimal("50"));
        testPortfolio.getPortfolioInstruments().addAll(List.of(pi1, pi2));
        portfolioRepository.save(testPortfolio);

        // Holding 추가
        holdingRepository.save(TestDataBuilder.createHolding(testPortfolio, aapl, new BigDecimal("4"), new BigDecimal("10")));
        holdingRepository.save(TestDataBuilder.createHolding(testPortfolio, msft, new BigDecimal("2"), new BigDecimal("20")));
    }

    @Test
    @DisplayName("PERFORMANCE 리포트 생성 — 두 종목 보유 예시")
    void generatePerformance_DevCondition() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.PERFORMANCE)
                    .portfolioName("Test Portfolio")
                    .build();

            DataResponse<ReportOutput> response = reportService.generateReport(input);

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getReportType()).isEqualTo("PERFORMANCE");
            assertThat(response.getData().getData()).contains("Apple");
            assertThat(response.getData().getData()).contains("Microsoft");
        }
    }

    @Test
    @DisplayName("ALLOCATION 리포트 생성 — 두 종목 보유 예시")
    void generateAllocation_DevCondition() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.ALLOCATION)
                    .portfolioName("Test Portfolio")
                    .build();

            DataResponse<ReportOutput> response = reportService.generateReport(input);

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getReportType()).isEqualTo("ALLOCATION");
        }
    }

    @Test
    @DisplayName("REBALANCING_HISTORY 리포트 생성 — 두 종목 보유 예시")
    void generateRebalancingHistory_DevCondition() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            GenerateReportInput input = GenerateReportInput.builder()
                    .reportType(ReportType.REBALANCING_HISTORY)
                    .portfolioName("Test Portfolio")
                    .build();

            DataResponse<ReportOutput> response = reportService.generateReport(input);

            assertThat(response.getData()).isNotNull();
            assertThat(response.getData().getReportType()).isEqualTo("REBALANCING_HISTORY");
        }
    }
}
