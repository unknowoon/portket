package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.constant.ReportType;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.GenerateReportInput;
import com.portket.app.dto.ReportInput;
import com.portket.app.dto.ReportOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.repository.*;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReportService 테스트")
class ReportServiceTest {

    @Mock
    private ReportRepository reportRepository;

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private HoldingRepository holdingRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private InstrumentTagRepository instrumentTagRepository;

    @Mock
    private ExchangeRateRepository exchangeRateRepository;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    private FxConversionService fxConversionService;
    private ReportService reportService;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument testInstrument;

    @BeforeEach
    void setUp() {
        // FxConversionService 는 ExchangeRateRepository mock 을 주입받은 real 인스턴스.
        // 기존 exchangeRateRepository stub 들이 FxConversionService 내부 경로로 그대로 재활용된다.
        fxConversionService = new FxConversionService(exchangeRateRepository);
        reportService = new ReportService(reportRepository, portfolioRepository, holdingRepository,
                transactionRepository, instrumentTagRepository, fxConversionService, objectMapper);
        testUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .build();

        testInstrument = Instrument.builder()
                .id(1L)
                .ticker("AAPL")
                .name("Apple Inc.")
                .currentPrice(new BigDecimal("150.00"))
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        testPortfolio = Portfolio.builder()
                .id(1L)
                .name("Test Portfolio")
                .user(testUser)
                .portfolioInstruments(new ArrayList<>())
                .build();
    }

    // ── createReport ──

    @Test
    @DisplayName("createReport() 정상")
    void createReport_Success() {
        ReportInput input = ReportInput.builder()
                .reportType("PERFORMANCE")
                .data("{\"test\":\"data\"}")
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            reportService.createReport(input);

            verify(reportRepository, times(1)).save(any(Report.class));
        }
    }

    @Test
    @DisplayName("createReport() reportType null → BizException(NOT_NULL)")
    void createReport_NullReportType_ThrowsBizException() {
        ReportInput input = ReportInput.builder()
                .reportType(null)
                .build();

        assertThatThrownBy(() -> reportService.createReport(input))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_NULL);
    }

    @Test
    @DisplayName("createReport() reportType 빈 문자열 → BizException(NOT_NULL)")
    void createReport_EmptyReportType_ThrowsBizException() {
        ReportInput input = ReportInput.builder()
                .reportType("")
                .build();

        assertThatThrownBy(() -> reportService.createReport(input))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.NOT_NULL);
    }

    @Test
    @DisplayName("createReport() 포트폴리오 있는 경우")
    void createReport_WithPortfolio() {
        ReportInput input = ReportInput.builder()
                .portfolioName("Test Portfolio")
                .reportType("ALLOCATION")
                .data("{}")
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));

            reportService.createReport(input);

            verify(reportRepository, times(1)).save(any(Report.class));
            verify(portfolioRepository, times(1)).findByUserAndName(testUser, "Test Portfolio");
        }
    }

    // ── listReports ──

    @Test
    @DisplayName("listReports() 전체 조회")
    void listReports_All() {
        Report report1 = Report.builder().id(1L).user(testUser).reportType("PERFORMANCE").data("{}").build();
        Report report2 = Report.builder().id(2L).user(testUser).reportType("ALLOCATION").data("{}").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(reportRepository.findByUser(testUser)).thenReturn(List.of(report1, report2));

            ListResponse<ReportOutput> result = reportService.listReports(null);

            assertThat(result.getTotalElements()).isEqualTo(2);
            assertThat(result.getData()).hasSize(2);
        }
    }

    @Test
    @DisplayName("listReports() 타입별 조회")
    void listReports_ByType() {
        Report report = Report.builder().id(1L).user(testUser).reportType("PERFORMANCE").data("{}").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(reportRepository.findByUserAndReportType(testUser, "PERFORMANCE")).thenReturn(List.of(report));

            ListResponse<ReportOutput> result = reportService.listReports("PERFORMANCE");

            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getData().get(0).getReportType()).isEqualTo("PERFORMANCE");
        }
    }

    // ── getReport ──

    @Test
    @DisplayName("getReport() 정상")
    void getReport_Success() {
        Report report = Report.builder().id(1L).user(testUser).reportType("PERFORMANCE").data("{\"k\":\"v\"}").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(reportRepository.findByIdAndUser(1L, testUser)).thenReturn(Optional.of(report));

            DataResponse<ReportOutput> result = reportService.getReport(1L);

            assertThat(result.isInqYn()).isTrue();
            assertThat(result.getData().getId()).isEqualTo(1L);
            assertThat(result.getData().getReportType()).isEqualTo("PERFORMANCE");
        }
    }

    @Test
    @DisplayName("getReport() NOT_FOUND")
    void getReport_NotFound() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(reportRepository.findByIdAndUser(999L, testUser)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reportService.getReport(999L))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).getErrorCode())
                    .isEqualTo(ErrorCode.NOT_FOUND);
        }
    }

    // ── deleteReport ──

    @Test
    @DisplayName("deleteReport() 정상")
    void deleteReport_Success() {
        Report report = Report.builder().id(1L).user(testUser).reportType("PERFORMANCE").data("{}").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(reportRepository.findByIdAndUser(1L, testUser)).thenReturn(Optional.of(report));

            reportService.deleteReport(1L);

            verify(reportRepository, times(1)).delete(report);
        }
    }

    @Test
    @DisplayName("deleteReport() NOT_FOUND")
    void deleteReport_NotFound() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(reportRepository.findByIdAndUser(999L, testUser)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> reportService.deleteReport(999L))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).getErrorCode())
                    .isEqualTo(ErrorCode.NOT_FOUND);
        }
    }

    // ── generateReport ──

    @Test
    @DisplayName("generateReport() PERFORMANCE — holdings 기반 평가금액/수익률 계산")
    void generateReport_Performance() {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.PERFORMANCE)
                .portfolioName("Test Portfolio")
                .build();

        Holding holding = Holding.builder()
                .id(1L)
                .portfolio(testPortfolio)
                .instrument(testInstrument)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("100.00"))
                .weight(new BigDecimal("100.00"))
                .build();

        ExchangeRate usdKrw = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1350.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));
            when(holdingRepository.findByPortfolio(testPortfolio)).thenReturn(List.of(holding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                    .thenReturn(List.of(usdKrw));
            when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));

            DataResponse<ReportOutput> result = reportService.generateReport(input);

            assertThat(result.isInqYn()).isTrue();
            assertThat(result.getData().getReportType()).isEqualTo("PERFORMANCE");
            // KRW 환산: 평가액 150 USD × 10 × 1350 = 2,025,000 / 원가 100 × 10 × 1350 = 1,350,000 / 수익률 50%
            assertThat(result.getData().getData()).contains("2025000.00");
            assertThat(result.getData().getData()).contains("1350000.00");
            assertThat(result.getData().getData()).contains("50.00");
            assertThat(result.getData().getData()).contains("세전 기준");
            verify(reportRepository, times(1)).save(any(Report.class));
        }
    }

    @Test
    @DisplayName("generateReport() ALLOCATION — 국가/통화/종목별 비중")
    void generateReport_Allocation() {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.ALLOCATION)
                .portfolioName("Test Portfolio")
                .build();

        Holding holding = Holding.builder()
                .id(1L)
                .portfolio(testPortfolio)
                .instrument(testInstrument)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("100.00"))
                .weight(new BigDecimal("100.00"))
                .build();

        ExchangeRate usdKrw = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1350.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));
            when(holdingRepository.findByPortfolio(testPortfolio)).thenReturn(List.of(holding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                    .thenReturn(List.of(usdKrw));
            when(instrumentTagRepository.findAllByInstrumentIn(anyList())).thenReturn(List.of());
            when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));

            DataResponse<ReportOutput> result = reportService.generateReport(input);

            assertThat(result.isInqYn()).isTrue();
            assertThat(result.getData().getReportType()).isEqualTo("ALLOCATION");
            // 단일 종목 → 비중 100% (scale=4, 마지막 종목 몰아주기 제거)
            assertThat(result.getData().getData()).contains("100.0000");
            assertThat(result.getData().getData()).contains("US");
            assertThat(result.getData().getData()).contains("USD");
            assertThat(result.getData().getData()).contains("세전 기준");
        }
    }

    @Test
    @DisplayName("generateReport() ALLOCATION — 태그별 비중 포함")
    void generateReport_Allocation_WithTags() {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.ALLOCATION)
                .portfolioName("Test Portfolio")
                .build();

        Tag techTag = Tag.builder().id(1L).name("Tech").user(testUser).build();
        InstrumentTag instrumentTag = InstrumentTag.builder()
                .id(1L).tag(techTag).instrument(testInstrument).build();

        Holding holding = Holding.builder()
                .id(1L).portfolio(testPortfolio).instrument(testInstrument)
                .quantity(new BigDecimal("10")).averagePrice(new BigDecimal("100.00"))
                .weight(new BigDecimal("100.00")).build();

        ExchangeRate usdKrw = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1350.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));
            when(holdingRepository.findByPortfolio(testPortfolio)).thenReturn(List.of(holding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                    .thenReturn(List.of(usdKrw));
            when(instrumentTagRepository.findAllByInstrumentIn(anyList())).thenReturn(List.of(instrumentTag));
            when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));

            DataResponse<ReportOutput> result = reportService.generateReport(input);

            assertThat(result.getData().getData()).contains("Tech");
        }
    }

    @Test
    @DisplayName("generateReport() REBALANCING_HISTORY — 목표/현재 비중 diff 기반 제안")
    void generateReport_RebalancingHistory() {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.REBALANCING_HISTORY)
                .portfolioName("Test Portfolio")
                .build();

        Holding holding = Holding.builder()
                .id(1L).portfolio(testPortfolio).instrument(testInstrument)
                .quantity(new BigDecimal("10")).averagePrice(new BigDecimal("100.00"))
                .weight(new BigDecimal("100.00")).build();

        ExchangeRate usdKrw = ExchangeRate.builder()
                .currencyPair("USDKRW")
                .rateDate(LocalDate.now())
                .close(new BigDecimal("1350.00"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));
            when(holdingRepository.findByPortfolio(testPortfolio)).thenReturn(List.of(holding));
            when(exchangeRateRepository.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(anyList(), any(LocalDate.class)))
                    .thenReturn(List.of(usdKrw));
            when(reportRepository.save(any(Report.class))).thenAnswer(inv -> inv.getArgument(0));

            DataResponse<ReportOutput> result = reportService.generateReport(input);

            assertThat(result.isInqYn()).isTrue();
            assertThat(result.getData().getReportType()).isEqualTo("REBALANCING_HISTORY");
            assertThat(result.getData().getData()).contains("Test Portfolio");
            assertThat(result.getData().getData()).contains("proposals");
            // PortfolioInstruments가 비어있으므로 보유 AAPL은 UNPLANNED 로 제안됨
            assertThat(result.getData().getData()).contains("AAPL");
            assertThat(result.getData().getData()).contains("UNPLANNED");
            assertThat(result.getData().getData()).contains("세전 기준");
        }
    }

    @Test
    @DisplayName("generateReport() UNSUPPORTED → BizException(UNSUPPORTED_REPORT_TYPE)")
    void generateReport_Unsupported() {
        GenerateReportInput input = GenerateReportInput.builder()
                .reportType(ReportType.CUSTOM)
                .portfolioName("Test Portfolio")
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));

            assertThatThrownBy(() -> reportService.generateReport(input))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).getErrorCode())
                    .isEqualTo(ErrorCode.UNSUPPORTED_REPORT_TYPE);
        }
    }

    // ── listReportsByPortfolio ──

    @Test
    @DisplayName("listReportsByPortfolio() 정상")
    void listReportsByPortfolio_Success() {
        Report report = Report.builder().id(1L).user(testUser).portfolio(testPortfolio)
                .reportType("PERFORMANCE").data("{}").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Test Portfolio"))
                    .thenReturn(Optional.of(testPortfolio));
            when(reportRepository.findByUserAndPortfolioId(testUser, 1L)).thenReturn(List.of(report));

            ListResponse<ReportOutput> result = reportService.listReportsByPortfolio("Test Portfolio");

            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getData().get(0).getPortfolioName()).isEqualTo("Test Portfolio");
        }
    }

    @Test
    @DisplayName("listReportsByPortfolio() 포트폴리오 NOT_FOUND")
    void listReportsByPortfolio_NotFound() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "NotExist"))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> reportService.listReportsByPortfolio("NotExist"))
                    .isInstanceOf(BizException.class)
                    .extracting(e -> ((BizException) e).getErrorCode())
                    .isEqualTo(ErrorCode.NOT_FOUND);
        }
    }
}
