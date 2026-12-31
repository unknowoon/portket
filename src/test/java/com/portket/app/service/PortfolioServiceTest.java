package com.portket.app.service;

import com.portket.app.constant.ComponentType;
import com.portket.app.constant.PortfolioRiskProfile;
import com.portket.app.domain.*;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.PortfolioMetaInput;
import com.portket.app.dto.PortfolioOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.finder.TagFinder;
import com.portket.app.repository.DividendRepository;
import com.portket.app.repository.FinancialGoalRepository;
import com.portket.app.repository.GoalRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("PortfolioService 테스트")
class PortfolioServiceTest {

    @Mock
    private PortfolioRepository portfolioRepository;

    @Mock
    private PortfolioFinder portfolioFinder;

    @Mock
    private InstrumentFinder instrumentFinder;

    @Mock
    private TagFinder tagFinder;

    @Mock
    private HoldingRepository holdingRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private GoalRepository goalRepository;

    @Mock
    private FinancialGoalRepository financialGoalRepository;

    @Mock
    private DividendRepository dividendRepository;

    @InjectMocks
    private PortfolioService portfolioService;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument testInstrument;
    private Tag testTag;

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .build();

        testPortfolio = Portfolio.builder()
                .id(1L)
                .name("My Portfolio")
                .user(testUser)
                .build();

        testInstrument = Instrument.builder()
                .id(1L)
                .ticker("AAPL")
                .name("Apple Inc.")
                .currentPrice(new BigDecimal("150.00"))
                .currency(com.portket.app.constant.Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        testTag = Tag.builder()
                .id(1L)
                .name("Tech")
                .user(testUser)
                .build();
    }

    @Test
    @DisplayName("포트폴리오 생성 성공 - INSTRUMENT 컴포넌트")
    void createPortfolio_WithInstrument_Success() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("AAPL")
                        .componentType(ComponentType.INSTRUMENT)
                        .weight(new BigDecimal("100"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("My Portfolio")
                .components(components)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "My Portfolio")).thenReturn(Optional.empty());
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);
            when(portfolioRepository.save(any(Portfolio.class))).thenReturn(testPortfolio);

            portfolioService.createPortfolio(input);

            verify(portfolioRepository, times(1)).save(any(Portfolio.class));
        }
    }

    @Test
    @DisplayName("포트폴리오 생성 성공 - TAG 컴포넌트")
    void createPortfolio_WithTag_Success() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("Tech")
                        .componentType(ComponentType.TAG)
                        .weight(new BigDecimal("100"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("Tag Portfolio")
                .components(components)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "Tag Portfolio")).thenReturn(Optional.empty());
            when(tagFinder.validOwner("Tech", testUser)).thenReturn(testTag);
            when(portfolioRepository.save(any(Portfolio.class))).thenReturn(testPortfolio);

            portfolioService.createPortfolio(input);

            verify(portfolioRepository, times(1)).save(any(Portfolio.class));
        }
    }

    @Test
    @DisplayName("포트폴리오 생성 실패 - 비중 합계가 100이 아님")
    void createPortfolio_InvalidWeight() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("AAPL")
                        .componentType(ComponentType.INSTRUMENT)
                        .weight(new BigDecimal("50"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("My Portfolio")
                .components(components)
                .build();

        assertThatThrownBy(() -> portfolioService.createPortfolio(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Total weight must be 100");
    }

    @Test
    @DisplayName("포트폴리오 생성 실패 - 이름 중복")
    void createPortfolio_DuplicateName() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("AAPL")
                        .componentType(ComponentType.INSTRUMENT)
                        .weight(new BigDecimal("100"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("My Portfolio")
                .components(components)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "My Portfolio")).thenReturn(Optional.of(testPortfolio));

            assertThatThrownBy(() -> portfolioService.createPortfolio(input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Already exist portfolio");
        }
    }

    @Test
    @DisplayName("포트폴리오 생성 실패 - 이름 비어있음")
    void createPortfolio_EmptyName() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("AAPL")
                        .componentType(ComponentType.INSTRUMENT)
                        .weight(new BigDecimal("100"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("")
                .components(components)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            assertThatThrownBy(() -> portfolioService.createPortfolio(input))
                    .isInstanceOf(BizException.class);
        }
    }

    @Test
    @DisplayName("포트폴리오 삭제 성공")
    void deletePortfolio_Success() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("My Portfolio", testUser)).thenReturn(testPortfolio);

            portfolioService.deletePortfolio("My Portfolio");

            verify(holdingRepository).deleteZeroQuantityByPortfolio(testPortfolio);
            verify(portfolioRepository, times(1)).delete(testPortfolio);
            verify(portfolioRepository).flush();
        }
    }

    @Test
    @DisplayName("삭제 직전 연관 데이터가 추가되어도 FK 충돌을 명시적인 400 오류로 반환")
    void deletePortfolio_ConcurrentReference_RejectsDelete() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("My Portfolio", testUser)).thenReturn(testPortfolio);
            doThrow(new DataIntegrityViolationException("foreign key violation"))
                    .when(portfolioRepository).flush();

            assertThatThrownBy(() -> portfolioService.deletePortfolio("My Portfolio"))
                    .isInstanceOfSatisfying(BizException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST);
                        assertThat(e.getAdditionalMessage()).contains("연결된 데이터");
                    });
        }
    }

    @Test
    @DisplayName("포트폴리오 목록 조회")
    void listPortfolio_Success() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.listPortfoliosWithName("My", 1L)).thenReturn(List.of());

            ListResponse<PortfolioOutput> result = portfolioService.listPortfolio("My");

            assertThat(result).isNotNull();
            assertThat(result.getTotalElements()).isEqualTo(0);
        }
    }

    @Test
    @DisplayName("포트폴리오 단건 조회")
    void getPortfolio_Success() {
        PortfolioOutput output = PortfolioOutput.builder().build();
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.get("My Portfolio", testUser)).thenReturn(output);

            DataResponse<PortfolioOutput> result = portfolioService.get("My Portfolio");

            assertThat(result).isNotNull();
            assertThat(result.getData()).isEqualTo(output);
        }
    }

    @Test
    @DisplayName("비중 업데이트 성공")
    void updateWeight_Success() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("AAPL")
                        .componentType(ComponentType.INSTRUMENT)
                        .weight(new BigDecimal("100"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("My Portfolio")
                .components(components)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("My Portfolio", testUser)).thenReturn(testPortfolio);
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);

            portfolioService.updateWeight(input);

            verify(portfolioFinder, times(1)).validOwner("My Portfolio", testUser);
        }
    }

    @Test
    @DisplayName("시각 메타 갱신 성공 — 4개 필드 모두 적용")
    void updateMeta_AllFields_Success() {
        PortfolioMetaInput input = PortfolioMetaInput.builder()
                .emoji("🍅")
                .color("oklch(0.7 0.1 30)")
                .riskProfile(PortfolioRiskProfile.GROWTH)
                .riskScore(70)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("My Portfolio", testUser)).thenReturn(testPortfolio);

            portfolioService.updateMeta("My Portfolio", input);

            assertThat(testPortfolio.getEmoji()).isEqualTo("🍅");
            assertThat(testPortfolio.getColor()).isEqualTo("oklch(0.7 0.1 30)");
            assertThat(testPortfolio.getRiskProfile()).isEqualTo(PortfolioRiskProfile.GROWTH);
            assertThat(testPortfolio.getRiskScore()).isEqualTo(70);
        }
    }

    @Test
    @DisplayName("시각 메타 갱신 — null 인 필드는 기존 값 보존(PATCH semantic)")
    void updateMeta_NullField_PreservesExisting() {
        // 기존에 emoji/color/riskProfile/riskScore 모두 설정된 portfolio
        Portfolio prefilled = Portfolio.builder()
                .id(2L).name("Pre Filled").user(testUser)
                .emoji("📈").color("blue")
                .riskProfile(PortfolioRiskProfile.CONSERVATIVE).riskScore(20)
                .build();

        // emoji 만 갱신 — 나머지는 null
        PortfolioMetaInput input = PortfolioMetaInput.builder()
                .emoji("🚀")
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Pre Filled", testUser)).thenReturn(prefilled);

            portfolioService.updateMeta("Pre Filled", input);

            assertThat(prefilled.getEmoji()).isEqualTo("🚀");
            assertThat(prefilled.getColor()).isEqualTo("blue");
            assertThat(prefilled.getRiskProfile()).isEqualTo(PortfolioRiskProfile.CONSERVATIVE);
            assertThat(prefilled.getRiskScore()).isEqualTo(20);
        }
    }

    @Test
    @DisplayName("시각 메타 갱신 실패 — 모든 필드 null 인 요청 거부")
    void updateMeta_AllFieldsNull_ThrowsException() {
        PortfolioMetaInput empty = PortfolioMetaInput.builder().build();

        assertThatThrownBy(() -> portfolioService.updateMeta("My Portfolio", empty))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least one");
    }

    @Test
    @DisplayName("시각 메타 갱신 실패 — 다른 사용자 소유 포트폴리오 차단")
    void updateMeta_NotOwner_ThrowsException() {
        PortfolioMetaInput input = PortfolioMetaInput.builder().emoji("🍅").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioFinder.validOwner("Other", testUser))
                    .thenThrow(new IllegalArgumentException("Not exist portfolio"));

            assertThatThrownBy(() -> portfolioService.updateMeta("Other", input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Not exist");
        }
    }

    @Test
    @DisplayName("컴포넌트 이름 비어있으면 실패")
    void createPortfolio_EmptyComponentName() {
        List<PortfolioComponentRequest> components = List.of(
                PortfolioComponentRequest.builder()
                        .name("")
                        .componentType(ComponentType.INSTRUMENT)
                        .weight(new BigDecimal("100"))
                        .build()
        );
        PortfolioInput input = PortfolioInput.builder()
                .name("My Portfolio")
                .components(components)
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findByUserAndName(testUser, "My Portfolio")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> portfolioService.createPortfolio(input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Not exist component name");
        }
    }
}
