package com.portket.integration;

import com.portket.app.constant.ComponentType;
import com.portket.app.domain.*;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.RebalanceProposalOutput;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.repository.*;
import com.portket.app.service.PortfolioService;
import com.portket.app.service.RebalanceProposalService;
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
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("리밸런싱 제안 이력 통합 테스트")
class RebalanceProposalIntegrationTest {

    @Autowired private RebalanceProposalService proposalService;
    @Autowired private PortfolioService portfolioService;
    @Autowired private UserRepository userRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;
    @Autowired private TagRepository tagRepository;

    private User testUser;
    private Portfolio portfolio;
    private Long portfolioId;
    private Instrument apple;
    private BigDecimal expectedPortfolioValue;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());

        // 리밸런싱은 전면 KRW 환산 — USD 종목이므로 USDKRW=1.0 시드로 native 기대치 보존.
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, BigDecimal.ONE);

        apple = TestHelper.findOrCreateInstrument(
                instrumentRepository, "AAPL", "Apple Inc.", new BigDecimal("150.00"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Prop Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(apple.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    )).build());
        }
        portfolio = portfolioRepository.findByUserAndName(testUser, "Prop Test").orElseThrow();
        portfolioId = portfolio.getId();

        BigDecimal quantity = new BigDecimal("100");
        holdingRepository.save(TestDataBuilder.createHolding(
                portfolio, apple, quantity, new BigDecimal("140.00")));
        expectedPortfolioValue = quantity.multiply(apple.getCurrentPrice()).setScale(2);
    }

    @Test
    @DisplayName("제안 생성 — 포트폴리오 현재 평가금액 기준으로 추천 박제")
    void create_PersistsRecommendation() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalanceProposalOutput out = proposalService.create(RebalancingInput.builder()
                    .portfolioId(portfolioId)
                    .build());

            assertThat(out.getId()).isNotNull();
            assertThat(out.getPortfolioId()).isEqualTo(portfolioId);
            assertThat(out.getTotalInvestmentAmount()).isEqualByComparingTo(expectedPortfolioValue);
            assertThat(out.getItems()).isNotEmpty();
            assertThat(out.getItems().get(0).getTicker()).isEqualTo(apple.getTicker());
        }
    }

    @Test
    @DisplayName("제안 목록 조회 — 같은 포트폴리오의 모든 제안이 createdAt 내림차순")
    void list_DescendingByCreatedAt() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalanceProposalOutput first = proposalService.create(
                    RebalancingInput.builder().portfolioId(portfolioId).build());
            RebalanceProposalOutput second = proposalService.create(
                    RebalancingInput.builder().portfolioId(portfolioId).build());

            List<RebalanceProposalOutput> all = proposalService.list(portfolioId);
            assertThat(all).hasSize(2);
            // 가장 최근에 만든 제안이 첫 번째 (DESC)
            assertThat(all.get(0).getId()).isEqualTo(second.getId());
            assertThat(all.get(1).getId()).isEqualTo(first.getId());
        }
    }

    @Test
    @DisplayName("제안 단건 조회 — 본인 소유만 접근 가능")
    void get_OwnedProposal_ReturnsItems() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalanceProposalOutput created = proposalService.create(
                    RebalancingInput.builder().portfolioId(portfolioId).build());

            RebalanceProposalOutput got = proposalService.get(created.getId());
            assertThat(got.getId()).isEqualTo(created.getId());
            assertThat(got.getItems()).hasSameSizeAs(created.getItems());
        }
    }

    @Test
    @DisplayName("감사 스냅샷 왕복 — create 직후와 재조회(get) 모두 감사 필드가 동일하게 채워진다")
    void create_And_Get_PreserveAuditSnapshot() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            RebalanceProposalOutput out = proposalService.create(RebalancingInput.builder()
                    .portfolioId(portfolioId)
                    .build());

            assertThat(out.getAppliedTauAbs()).isNotNull();
            assertThat(out.getAppliedTauRel()).isNotNull();
            assertThat(out.getOverallAction()).isIn("HOLD", "REBALANCE");
            assertThat(out.getAsOf()).isNotNull();
            assertThat(out.getAmountCurrency()).isEqualTo("KRW");
            assertThat(out.getTargetsRenormalized()).isNotNull();
            assertThat(out.getAssetClassItems()).isNotEmpty();
            assertThat(out.getComponentItems()).isNotEmpty();
            assertThat(out.getTradePlanAvailable()).isTrue();
            assertThat(out.getTradePlanUnavailableReason()).isNull();

            RebalanceProposalOutput got = proposalService.get(out.getId());

            assertThat(got.getAppliedTauAbs()).isEqualByComparingTo(out.getAppliedTauAbs());
            assertThat(got.getAppliedTauRel()).isEqualByComparingTo(out.getAppliedTauRel());
            assertThat(got.getOverallAction()).isEqualTo(out.getOverallAction());
            // asOf 는 메모리(나노초) → DB TIMESTAMPTZ(마이크로초) 왕복에서 절삭된다.
            // Linux 클록은 나노초 정밀도라 동등 비교는 CI 에서 깨진다 — 1µs 허용 비교.
            assertThat(got.getAsOf()).isCloseTo(out.getAsOf(), within(1, ChronoUnit.MICROS));
            assertThat(got.getAmountCurrency()).isEqualTo(out.getAmountCurrency());
            assertThat(got.getTargetsRenormalized()).isEqualTo(out.getTargetsRenormalized());
            assertThat(got.getAssetClassItems()).hasSameSizeAs(out.getAssetClassItems());
            assertThat(got.getComponentItems()).usingRecursiveComparison().isEqualTo(out.getComponentItems());
            assertThat(got.getTradePlanAvailable()).isEqualTo(out.getTradePlanAvailable());
            assertThat(got.getTradePlanUnavailableReason()).isEqualTo(out.getTradePlanUnavailableReason());
        }
    }

    @Test
    @DisplayName("태그 진단을 보존 — 현재 목표가 바뀌어도 저장한 제안의 태그 진단을 유지")
    void tagDiagnosis_RemainsSnapshotAfterTargetsChange() {
        Tag tag = Tag.builder().name("장기-" + testUser.getId()).user(testUser).build();
        tag.addInstrumentTags(List.of(InstrumentTag.builder().tag(tag).instrument(apple).build()));
        tagRepository.save(tag);
        portfolio.getPortfolioInstruments().clear();
        portfolio.getPortfolioTags().add(PortfolioTag.builder().portfolio(portfolio).tag(tag)
                .weight(new BigDecimal("100")).build());
        portfolioRepository.saveAndFlush(portfolio);

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            RebalanceProposalOutput created = proposalService.create(
                    RebalancingInput.builder().portfolioId(portfolioId).build());
            assertThat(created.getItems()).isEmpty();
            assertThat(created.getTradePlanAvailable()).isFalse();
            assertThat(created.getTradePlanUnavailableReason()).contains("종목별 목표");

            portfolio.getPortfolioTags().clear();
            portfolio.getPortfolioInstruments().add(TestDataBuilder.createPortfolioInstrument(
                    portfolio, apple, new BigDecimal("100")));
            portfolioRepository.saveAndFlush(portfolio);

            RebalanceProposalOutput stored = proposalService.get(created.getId());
            assertThat(stored.getComponentItems()).singleElement().satisfies(component -> {
                assertThat(component.getKind()).isEqualTo(ComponentType.TAG);
                assertThat(component.getName()).isEqualTo(tag.getName());
                assertThat(component.getCurrentWeight()).isEqualByComparingTo("100");
            });
            assertThat(stored.getTradePlanAvailable()).isFalse();
        }
    }

    @Test
    @DisplayName("데이터 부족 진단과 null 편차를 저장하고 재조회해도 HOLD로 바꾸지 않는다")
    void unavailableDiagnosis_IsPersistedWithoutInventingHold() {
        apple.updateCurrentPrice(null);
        instrumentRepository.saveAndFlush(apple);

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            RebalanceProposalOutput created = proposalService.create(
                    RebalancingInput.builder().portfolioId(portfolioId).build());
            RebalanceProposalOutput stored = proposalService.get(created.getId());

            assertThat(stored.getOverallAction()).isEqualTo("DATA_UNAVAILABLE");
            assertThat(stored.getTradePlanAvailable()).isFalse();
            assertThat(stored.getUnpricedInstruments()).hasSize(1);
            assertThat(stored.getComponentItems()).singleElement().satisfies(component -> {
                assertThat(component.getCurrentWeight()).isNull();
                assertThat(component.getDeltaAbsWeight()).isNull();
            });
        }
    }
}
