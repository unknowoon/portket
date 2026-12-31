package com.portket.integration;

import com.portket.app.constant.ComponentType;
import com.portket.app.domain.*;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.RebalancePolicyInput;
import com.portket.app.dto.RebalancePolicyOutput;
import com.portket.app.repository.*;
import com.portket.app.service.PortfolioService;
import com.portket.app.service.RebalancePolicyService;
import com.portket.util.TestDataBuilder;
import com.portket.util.TestHelper;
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
@DisplayName("리밸런싱 정책 통합 테스트")
class RebalancePolicyIntegrationTest {

    @Autowired private RebalancePolicyService policyService;
    @Autowired private PortfolioService portfolioService;
    @Autowired private UserRepository userRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private PortfolioRepository portfolioRepository;

    private User testUser;
    private Long portfolioId;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        Instrument apple = TestHelper.findOrCreateInstrument(
                instrumentRepository, "AAPL", "Apple Inc.", new BigDecimal("150.00"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(apple.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    )).build());
        }
        portfolioId = portfolioRepository.findByUserAndName(testUser, "Test").orElseThrow().getId();
    }

    @Test
    @DisplayName("정책 미설정 포트폴리오 — GET 시 기본값(band=5, drift=25, isDefault=true)")
    void get_NoPolicy_ReturnsDefaults() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalancePolicyOutput out = policyService.get(portfolioId);

            assertThat(out.isDefault()).isTrue();
            assertThat(out.getTargetBand()).isEqualByComparingTo("5.00");
            assertThat(out.getDriftThreshold()).isEqualByComparingTo("25.00");
        }
    }

    @Test
    @DisplayName("정책 upsert — 첫 PUT 은 INSERT")
    void upsert_FirstTime_Insert() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalancePolicyOutput out = policyService.upsert(portfolioId, RebalancePolicyInput.builder()
                    .targetBand(new BigDecimal("3.5"))
                    .driftThreshold(new BigDecimal("8.0"))
                    .build());

            assertThat(out.isDefault()).isFalse();
            assertThat(out.getTargetBand()).isEqualByComparingTo("3.5");
            assertThat(out.getDriftThreshold()).isEqualByComparingTo("8.0");
        }
    }

    @Test
    @DisplayName("정책 upsert — 두 번째 PUT 은 UPDATE, null 인 필드는 보존")
    void upsert_SecondTime_PartialUpdate() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            policyService.upsert(portfolioId, RebalancePolicyInput.builder()
                    .targetBand(new BigDecimal("3.5"))
                    .driftThreshold(new BigDecimal("8.0"))
                    .build());

            // band 만 변경, drift 는 null
            RebalancePolicyOutput out = policyService.upsert(portfolioId, RebalancePolicyInput.builder()
                    .targetBand(new BigDecimal("4.0"))
                    .build());

            assertThat(out.getTargetBand()).isEqualByComparingTo("4.0");
            assertThat(out.getDriftThreshold()).isEqualByComparingTo("8.0");
        }
    }
}
