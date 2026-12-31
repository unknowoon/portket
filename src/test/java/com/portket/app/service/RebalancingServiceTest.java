package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.ComponentType;
import com.portket.app.domain.*;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.dto.RebalancingOutput;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.RebalancePolicyRepository;
import com.portket.exception.BizException;
import com.portket.util.system.SecurityUtils;
import com.portket.util.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("RebalancingService 테스트")
class RebalancingServiceTest {

    @Mock private PortfolioRepository portfolioRepository;
    @Mock private HoldingRepository holdingRepository;
    @Mock private RebalancePolicyRepository policyRepository;
    @Mock private FxConversionService fxConversionService;

    @InjectMocks private RebalancingService rebalancingService;

    private User testUser;
    private Portfolio testPortfolio;
    private Instrument appleStock;
    private Instrument googleStock;

    @BeforeEach
    void setUp() {
        testUser = User.builder().id(1L).email("test@example.com").name("Test User").build();
        testPortfolio = Portfolio.builder().id(1L).name("Test Portfolio").user(testUser).build();

        // 정책 행이 없으면 RebalancingService 가 기본값(5%p / 25%) 으로 동작.
        // 각 테스트에서 별도로 stub 하지 않는 한 정책 비어 있는 상태로 본다.
        lenient().when(policyRepository.findByPortfolioId(anyLong())).thenReturn(Optional.empty());

        // FX 는 항등 스텁(1 USD = 1 KRW) — 기존 native 기대치를 그대로 보존한다.
        // 가격 null 종목은 toKrwOrEmpty 호출 전에 NO_PRICE 로 걸러지므로 항등 스텁과 충돌 없음.
        lenient().when(fxConversionService.loadFxMap(any())).thenReturn(Map.of());
        lenient().when(fxConversionService.toKrwOrEmpty(any(), any(), any()))
                .thenAnswer(inv -> Optional.ofNullable(inv.getArgument(0)));

        // 두 종목을 서로 다른 자산군에 둠 — 자산군 단위 트리거를 검증할 수 있도록.
        appleStock = Instrument.builder()
                .id(1L).ticker("AAPL").name("Apple Inc.")
                .currentPrice(new BigDecimal("150.00"))
                .country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK)
                .build();

        googleStock = Instrument.builder()
                .id(2L).ticker("GOOGL").name("Google Inc.")
                .currentPrice(new BigDecimal("2000.00"))
                .country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND)
                .build();
    }

    private Portfolio withInstruments(BigDecimal w1, BigDecimal w2) {
        PortfolioInstrument pi1 = TestDataBuilder.createPortfolioInstrument(testPortfolio, appleStock, w1);
        PortfolioInstrument pi2 = TestDataBuilder.createPortfolioInstrument(testPortfolio, googleStock, w2);
        return Portfolio.builder().id(1L).name("Test Portfolio").user(testUser)
                .portfolioInstruments(Arrays.asList(pi1, pi2))
                .build();
    }

    @Test
    @DisplayName("포트폴리오 현재 평가금액(holdings × currentPrice) 만으로 추천을 만든다 — 외부 자본 입력 없음")
    void calculateRebalancing_UsesPortfolioValueAsBase() {
        // AAPL 20주 × 150 = 3000, GOOGL 1주 × 2000 = 2000 → portfolioValue = 5000
        // 목표 비중 AAPL 60%, GOOGL 40%
        // AAPL targetValue = 3000, GOOGL targetValue = 2000 → HOLD/HOLD
        Portfolio portfolio = withInstruments(new BigDecimal("60"), new BigDecimal("40"));
        Holding h1 = TestDataBuilder.createHolding(portfolio, appleStock, new BigDecimal("20"), new BigDecimal("140"));
        Holding h2 = TestDataBuilder.createHolding(portfolio, googleStock, new BigDecimal("1"), new BigDecimal("1900"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(h1, h2));

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("5000.00");

            RebalancingOutput.RebalancingItem apple = byTicker(result, "AAPL");
            assertThat(apple.getTargetValue()).isEqualByComparingTo("3000.00");
            assertThat(apple.getCurrentValue()).isEqualByComparingTo("3000.00");
            assertThat(apple.getCurrentWeight()).isEqualByComparingTo("60.00");
            assertThat(apple.getAction()).isEqualTo("HOLD");

            RebalancingOutput.RebalancingItem google = byTicker(result, "GOOGL");
            assertThat(google.getTargetValue()).isEqualByComparingTo("2000.00");
            assertThat(google.getCurrentValue()).isEqualByComparingTo("2000.00");
            assertThat(google.getCurrentWeight()).isEqualByComparingTo("40.00");
            assertThat(google.getAction()).isEqualTo("HOLD");
        }
    }

    @Test
    @DisplayName("현재 비중이 목표에서 벗어났으면 BUY/SELL 추천")
    void calculateRebalancing_SuggestsBuyAndSell() {
        // AAPL 20주(=3000) 만 보유 (GOOGL 0주), portfolioValue = 3000
        // 목표 AAPL 30%(=900, 6주) · GOOGL 70%(=2100, 1주) → AAPL SELL, GOOGL BUY
        Portfolio portfolio = withInstruments(new BigDecimal("30"), new BigDecimal("70"));
        Holding h1 = TestDataBuilder.createHolding(portfolio, appleStock, new BigDecimal("20"), new BigDecimal("140"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(h1));

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("3000.00");
            assertThat(byTicker(result, "AAPL").getAction()).isEqualTo("SELL");
            assertThat(byTicker(result, "GOOGL").getAction()).isEqualTo("BUY");
        }
    }

    @Test
    @DisplayName("보유 자산이 없으면 DATA_UNAVAILABLE — HOLD 또는 매수 수량을 제시하지 않는다")
    void calculateRebalancing_EmptyHoldings_Unavailable() {
        Portfolio portfolio = withInstruments(new BigDecimal("60"), new BigDecimal("40"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Collections.emptyList());

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());
            assertThat(out.getAction()).isEqualTo("DATA_UNAVAILABLE");
            assertThat(out.isTradePlanAvailable()).isFalse();
            assertThat(out.getTradePlanUnavailableReason()).contains("보유 자산");
            assertThat(out.getItems()).allSatisfy(item ->
                    assertThat(item.getRequiredQuantity()).isZero());
        }
    }

    @Test
    @DisplayName("포트폴리오를 찾을 수 없으면 NOT_FOUND")
    void calculateRebalancing_PortfolioNotFound() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(999L)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(999L).build()))
                    .isInstanceOf(BizException.class)
                    .hasMessageContaining("조회 결과가 없습니다");
        }
    }

    @Test
    @DisplayName("타인의 포트폴리오 요청은 NOT_FOUND — 리소스 존재를 노출하지 않는다")
    void calculateRebalancing_Unauthorized() {
        User otherUser = User.builder().id(2L).email("other@example.com").name("Other").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(otherUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(testPortfolio));

            assertThatThrownBy(() -> rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build()))
                    .isInstanceOf(BizException.class)
                    .hasMessageContaining("조회 결과가 없습니다");
        }
    }

    @Test
    @DisplayName("포트폴리오에 상품이 비어 있으면 거부")
    void calculateRebalancing_NoInstruments() {
        Portfolio portfolio = Portfolio.builder().id(1L).name("Test").user(testUser)
                .portfolioInstruments(Collections.emptyList()).build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));

            assertThatThrownBy(() -> rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build()))
                    .isInstanceOf(BizException.class)
                    .hasMessageContaining("올바르지 않은 입력값 형식입니다");
        }
    }

    @Test
    @DisplayName("종목별 목표 비중 합이 100% 아니면 거부")
    void calculateRebalancing_InvalidWeightSum() {
        Portfolio portfolio = withInstruments(new BigDecimal("50"), new BigDecimal("40"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));

            assertThatThrownBy(() -> rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build()))
                    .isInstanceOf(BizException.class)
                    .hasMessageContaining("올바르지 않은 입력값 형식입니다");
        }
    }

    @Test
    @DisplayName("가격 결측은 DATA_UNAVAILABLE — 목표를 재정규화하거나 HOLD로 판정하지 않는다")
    void calculateRebalancing_NullPrice_Handled() {
        Instrument nullPriceStock = Instrument.builder()
                .id(3L).ticker("NEW").name("New")
                .currentPrice(null)
                .country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.REIT)
                .build();

        PortfolioInstrument pi1 = TestDataBuilder.createPortfolioInstrument(testPortfolio, appleStock, new BigDecimal("60"));
        PortfolioInstrument pi2 = TestDataBuilder.createPortfolioInstrument(testPortfolio, nullPriceStock, new BigDecimal("40"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("Test").user(testUser)
                .portfolioInstruments(Arrays.asList(pi1, pi2)).build();

        Holding h1 = TestDataBuilder.createHolding(portfolio, appleStock, new BigDecimal("20"), new BigDecimal("140"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(h1));

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("3000.00");
            assertThat(result.getItems()).hasSize(2);

            // 결측 종목은 계산에서 제외되고 현황만 표기된다.
            RebalancingOutput.RebalancingItem nullItem = byTicker(result, "NEW");
            assertThat(nullItem.getPriced()).isFalse();
            assertThat(nullItem.getCurrentPrice()).isNull();
            assertThat(nullItem.getCurrentValue()).isNull();
            assertThat(nullItem.getRequiredQuantity()).isEqualByComparingTo("0");
            assertThat(nullItem.getAction()).isEqualTo("HOLD");

            // 누락 상태를 명시하고 사용자가 설정한 목표를 바꾸지 않는다.
            assertThat(result.isTargetsRenormalized()).isFalse();
            assertThat(result.getUnpricedInstruments())
                    .extracting(RebalancingOutput.UnpricedInstrument::getTicker)
                    .containsExactly("NEW");
            assertThat(result.getUnpricedInstruments().get(0).getReason()).isEqualTo("NO_PRICE");

            RebalancingOutput.RebalancingItem apple = byTicker(result, "AAPL");
            assertThat(apple.getTargetWeight()).isEqualByComparingTo("60");
            assertThat(apple.getEffectiveTargetWeight()).isNull();
            assertThat(result.getAction()).isEqualTo("DATA_UNAVAILABLE");
            assertThat(result.isTradePlanAvailable()).isFalse();
            assertThat(result.getComponentItems()).allSatisfy(item -> {
                assertThat(item.getCurrentWeight()).isNull();
                assertThat(item.getDeltaAbsWeight()).isNull();
            });
        }
    }

    @Test
    @DisplayName("이중 밴드 — 두 밴드 모두 안쪽이면 HOLD 로 트리거 안 됨")
    void calculateRebalancing_BothBandsWithin_HoldsAll() {
        // 자산군 STOCK/BOND 분리. 목표 50/50, 현재 51/49 (자산군 비중도 51/49) → d_abs ±1%p, d_rel ±2% → HOLD
        Instrument a = Instrument.builder().id(11L).ticker("A").name("A")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument b = Instrument.builder().id(12L).ticker("B").name("B")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND).build();

        PortfolioInstrument piA = TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("50"));
        PortfolioInstrument piB = TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("50"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("P").user(testUser)
                .portfolioInstruments(Arrays.asList(piA, piB)).build();

        // 현재 51주/49주 → 51%/49% (d_abs ±1%p ≤ 5%p, d_rel ±2% ≤ 25%) → HOLD
        Holding hA = TestDataBuilder.createHolding(portfolio, a, new BigDecimal("51"), new BigDecimal("100"));
        Holding hB = TestDataBuilder.createHolding(portfolio, b, new BigDecimal("49"), new BigDecimal("100"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(hA, hB));

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(out.getAction()).isEqualTo("HOLD");
            assertThat(out.getBreaches()).isEmpty();
            assertThat(out.getTotalCost()).isEqualByComparingTo("0");
            assertThat(out.getAsOf()).isNotNull();
            // 모든 종목은 HOLD 로 고정, requiredQuantity = 0
            for (RebalancingOutput.RebalancingItem i : out.getItems()) {
                assertThat(i.getAction()).isEqualTo("HOLD");
                assertThat(i.getRequiredQuantity()).isEqualByComparingTo("0");
                assertThat(i.isBreached()).isFalse();
            }
            // 적용된 임계값은 기본값(정책 없음)
            assertThat(out.getAppliedTauAbs()).isEqualByComparingTo("5.00");
            assertThat(out.getAppliedTauRel()).isEqualByComparingTo("25.00");
        }
    }

    @Test
    @DisplayName("이중 밴드 — 자산군 비중이 절대 밴드만 초과해도 REBALANCE 트리거")
    void calculateRebalancing_AbsoluteBandOnly_Rebalances() {
        // 자산군 STOCK/BOND 분리. 목표 50/50, 현재 60/40 → 자산군 d_abs ±10%p > 5%p → 절대 이탈 → REBALANCE
        Instrument a = Instrument.builder().id(11L).ticker("A").name("A")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument b = Instrument.builder().id(12L).ticker("B").name("B")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND).build();

        PortfolioInstrument piA = TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("50"));
        PortfolioInstrument piB = TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("50"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("P").user(testUser)
                .portfolioInstruments(Arrays.asList(piA, piB)).build();
        Holding hA = TestDataBuilder.createHolding(portfolio, a, new BigDecimal("60"), new BigDecimal("100"));
        Holding hB = TestDataBuilder.createHolding(portfolio, b, new BigDecimal("40"), new BigDecimal("100"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(hA, hB));

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(out.getAction()).isEqualTo("REBALANCE");
            // breaches 는 자산군 이름 — STOCK·BOND 둘 다 ±10%p 이탈
            assertThat(out.getBreaches()).containsExactlyInAnyOrder("STOCK", "BOND");
            assertThat(byTicker(out, "A").getAction()).isEqualTo("SELL");
            assertThat(byTicker(out, "B").getAction()).isEqualTo("BUY");
        }
    }

    @Test
    @DisplayName("이중 밴드 — 자산군 비중이 상대 밴드만 초과해도 REBALANCE 트리거")
    void calculateRebalancing_RelativeBandOnly_Rebalances() {
        // 자산군 STOCK/BOND 분리. 목표 10/90, 현재 13/87
        //   STOCK: d_abs +3%p (≤ 5%p), d_rel +30% (> 25%) → 상대 이탈 → breach
        //   BOND : d_abs -3%p (≤ 5%p), d_rel -3.33% (≤ 25%) → not breached
        // 한 자산군이라도 이탈이면 overall = REBALANCE
        Instrument a = Instrument.builder().id(11L).ticker("A").name("A")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument b = Instrument.builder().id(12L).ticker("B").name("B")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND).build();

        PortfolioInstrument piA = TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("10"));
        PortfolioInstrument piB = TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("90"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("P").user(testUser)
                .portfolioInstruments(Arrays.asList(piA, piB)).build();
        Holding hA = TestDataBuilder.createHolding(portfolio, a, new BigDecimal("13"), new BigDecimal("100"));
        Holding hB = TestDataBuilder.createHolding(portfolio, b, new BigDecimal("87"), new BigDecimal("100"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(hA, hB));

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(out.getAction()).isEqualTo("REBALANCE");
            assertThat(out.getBreaches()).containsExactly("STOCK"); // STOCK 만 breach
            assertThat(byTicker(out, "A").isBreached()).isTrue();
            assertThat(byTicker(out, "B").isBreached()).isFalse();
        }
    }

    @Test
    @DisplayName("정책 행이 있으면 정책의 τ_abs/τ_rel 을 사용 — 좁아진 0.50 %p 밴드는 1%p 이탈도 잡는다")
    void calculateRebalancing_UsesPolicyThresholds() {
        // 자산군 STOCK/BOND 분리. 목표 50/50, 현재 51/49 — 자산군 d_abs ±1%p, d_rel ±2%
        //   기본 정책(5/25) 이면 HOLD. 정책 τ_abs=0.50, τ_rel=25 로 좁히면 절대 이탈 트리거.
        Instrument a = Instrument.builder().id(11L).ticker("A").name("A")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument b = Instrument.builder().id(12L).ticker("B").name("B")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND).build();

        PortfolioInstrument piA = TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("50"));
        PortfolioInstrument piB = TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("50"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("P").user(testUser)
                .portfolioInstruments(Arrays.asList(piA, piB)).build();
        Holding hA = TestDataBuilder.createHolding(portfolio, a, new BigDecimal("51"), new BigDecimal("100"));
        Holding hB = TestDataBuilder.createHolding(portfolio, b, new BigDecimal("49"), new BigDecimal("100"));

        com.portket.app.domain.RebalancePolicy policy =
                com.portket.app.domain.RebalancePolicy.builder()
                        .portfolioId(1L)
                        .portfolio(portfolio)
                        .targetBand(new BigDecimal("0.50"))    // τ_abs 좁힘
                        .driftThreshold(new BigDecimal("25.00"))
                        .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(hA, hB));
            when(policyRepository.findByPortfolioId(1L)).thenReturn(Optional.of(policy));

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(out.getAction()).isEqualTo("REBALANCE");
            assertThat(out.getAppliedTauAbs()).isEqualByComparingTo("0.50");
            assertThat(out.getAppliedTauRel()).isEqualByComparingTo("25.00");
        }
    }

    @Test
    @DisplayName("비중 합 검증 — 100 ±0.01 %p 허용오차 안이면 통과")
    void calculateRebalancing_WeightSumTolerance() {
        // 100.005 합 — 기존 엄격 비교에선 fail 이었지만 새 허용오차(±0.01)에서는 통과
        Portfolio portfolio = withInstruments(new BigDecimal("60.005"), new BigDecimal("40.000"));
        Holding h1 = TestDataBuilder.createHolding(portfolio, appleStock, new BigDecimal("20"), new BigDecimal("140"));
        Holding h2 = TestDataBuilder.createHolding(portfolio, googleStock, new BigDecimal("1"), new BigDecimal("1900"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(h1, h2));

            // 예외 없이 결과 반환되어야 한다
            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());
            assertThat(out).isNotNull();
        }
    }

    @Test
    @DisplayName("종목 목표에 맞게 조정 — 같은 자산군의 미보유 종목을 매수하고 매도금액 안에서 충당")
    void calculateRebalancing_IndividualTargets_FundsMissingHoldingFromSales() {
        // STOCK(A 40%, B 10%) / BOND(C 50%). A 만 90주 보유, B 0주, C 10주 → STOCK 90%(과보유), BOND 10%.
        // A 목표 40주로 50주 매도, B 목표 10주로 매수, C 목표 50주로 40주 매수. 추가자금 없이 균형.
        Instrument a = Instrument.builder().id(21L).ticker("A2").name("A2")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument b = Instrument.builder().id(22L).ticker("B2").name("B2")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument c = Instrument.builder().id(23L).ticker("C2").name("C2")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND).build();

        PortfolioInstrument piA = TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("40"));
        PortfolioInstrument piB = TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("10"));
        PortfolioInstrument piC = TestDataBuilder.createPortfolioInstrument(testPortfolio, c, new BigDecimal("50"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("P").user(testUser)
                .portfolioInstruments(Arrays.asList(piA, piB, piC)).build();

        Holding hA = TestDataBuilder.createHolding(portfolio, a, new BigDecimal("90"), new BigDecimal("100"));
        Holding hC = TestDataBuilder.createHolding(portfolio, c, new BigDecimal("10"), new BigDecimal("100"));
        // B 는 보유가 전혀 없음 (holdings 목록에 등장하지 않음).

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(hA, hC));

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(out.getAction()).isEqualTo("REBALANCE");
            assertThat(out.getTotalInvestmentAmount()).isEqualByComparingTo("10000.00");

            RebalancingOutput.RebalancingItem itemA = byTicker(out, "A2");
            assertThat(itemA.getAction()).isEqualTo("SELL");
            assertThat(itemA.getRequiredQuantity()).isEqualByComparingTo("50.0000");
            assertThat(itemA.getRequiredQuantity()).isLessThanOrEqualTo(itemA.getCurrentQuantity());

            RebalancingOutput.RebalancingItem itemB = byTicker(out, "B2");
            assertThat(itemB.getAction()).isEqualTo("BUY");
            assertThat(itemB.getRequiredQuantity()).isEqualByComparingTo("10.0000");
            assertThat(itemB.getCurrentQuantity()).isEqualByComparingTo("0");
            assertThat(byTicker(out, "C2").getRequiredQuantity()).isEqualByComparingTo("40.0000");
            assertThat(out.getTotalCost()).isEqualByComparingTo("5000.00");
            assertFundedBySales(out);
        }
    }

    @Test
    @DisplayName("소수 수량 — 가격이 나눠떨어지지 않으면 requiredQuantity 가 소수 4자리(DOWN)로 산출된다")
    void calculateRebalancing_FractionalQuantity_RoundedDownToScale4() {
        // STOCK(A, 가격 97) 60주, BOND(B, 가격 100) 40주. 목표 50/50 → STOCK SELL 델타 -910
        // requiredQty = -910 / 97 = -9.381443... → DOWN 절사 -9.3814 (정수로 나눠떨어지지 않음)
        Instrument a = Instrument.builder().id(31L).ticker("A3").name("A3")
                .currentPrice(new BigDecimal("97")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();
        Instrument b = Instrument.builder().id(32L).ticker("B3").name("B3")
                .currentPrice(new BigDecimal("100")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.BOND).build();

        PortfolioInstrument piA = TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("50"));
        PortfolioInstrument piB = TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("50"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("P").user(testUser)
                .portfolioInstruments(Arrays.asList(piA, piB)).build();

        Holding hA = TestDataBuilder.createHolding(portfolio, a, new BigDecimal("60"), new BigDecimal("97"));
        Holding hB = TestDataBuilder.createHolding(portfolio, b, new BigDecimal("40"), new BigDecimal("100"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(hA, hB));

            RebalancingOutput out = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(out.getAction()).isEqualTo("REBALANCE");
            RebalancingOutput.RebalancingItem itemA = byTicker(out, "A3");
            assertThat(itemA.getAction()).isEqualTo("SELL");
            assertThat(itemA.getRequiredQuantity().scale()).isEqualTo(4);
            assertThat(itemA.getRequiredQuantity()).isEqualByComparingTo("9.3814");
            assertFundedBySales(out);
        }
    }

    @Test
    @DisplayName("환율 결측(NO_FX) — toKrwOrEmpty 가 빈 값이면 priced=false, unpricedInstruments 에 NO_FX 로 기록되고 NAV 에서 제외")
    void calculateRebalancing_NoFx_MarkedUnpriced() {
        Portfolio portfolio = withInstruments(new BigDecimal("60"), new BigDecimal("40"));
        Holding h1 = TestDataBuilder.createHolding(portfolio, appleStock, new BigDecimal("20"), new BigDecimal("140"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(h1));
            // GOOGL 가격에 대해서만 환율 결측(empty) 을 반환하도록 override — AAPL 은 기본 항등 스텁 유지.
            when(fxConversionService.toKrwOrEmpty(
                    org.mockito.ArgumentMatchers.eq(googleStock.getCurrentPrice()), any(), any()))
                    .thenReturn(Optional.empty());

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("3000.00");

            RebalancingOutput.RebalancingItem google = byTicker(result, "GOOGL");
            assertThat(google.getPriced()).isFalse();
            assertThat(google.getCurrentPrice()).isNull();
            assertThat(google.getCurrentValue()).isNull();

            assertThat(result.isTargetsRenormalized()).isFalse();
            assertThat(result.getUnpricedInstruments())
                    .extracting(RebalancingOutput.UnpricedInstrument::getTicker)
                    .containsExactly("GOOGL");
            assertThat(result.getUnpricedInstruments().get(0).getReason()).isEqualTo("NO_FX");

            RebalancingOutput.RebalancingItem apple = byTicker(result, "AAPL");
            assertThat(apple.getPriced()).isTrue();
            assertThat(apple.getEffectiveTargetWeight()).isNull();
            assertThat(result.getAction()).isEqualTo("DATA_UNAVAILABLE");
            assertThat(result.isTradePlanAvailable()).isFalse();
            assertThat(result.getItems()).allSatisfy(item -> assertThat(item.getRequiredQuantity()).isZero());
        }
    }

    @Test
    @DisplayName("목표에 정의되지 않은 보유 종목이 있으면 추천을 거부한다")
    void calculateRebalancing_UndefinedHoldingInstrument_Throws() {
        PortfolioInstrument piApple = TestDataBuilder.createPortfolioInstrument(testPortfolio, appleStock, new BigDecimal("100"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("Test").user(testUser)
                .portfolioInstruments(Arrays.asList(piApple)).build();

        // GOOGL 은 목표(portfolioInstruments)에 없는데 보유만 존재.
        Holding undefinedHolding = TestDataBuilder.createHolding(portfolio, googleStock, new BigDecimal("1"), new BigDecimal("1900"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(undefinedHolding));

            assertThatThrownBy(() -> rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build()))
                    .isInstanceOf(BizException.class)
                    .hasMessageContaining("목표에 정의되지 않은 보유 종목");
        }
    }

    @Test
    @DisplayName("다통화 정합 — USD 종목이 환율 1400 으로 환산되어 NAV·targetValue 가 KRW 기준으로 산출된다")
    void calculateRebalancing_MultiCurrency_ConvertsToKrw() {
        Instrument usdStock = Instrument.builder().id(41L).ticker("USD1").name("USD Stock")
                .currentPrice(new BigDecimal("150.00")).country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD)
                .assetClass(com.portket.app.constant.AssetClass.STOCK).build();

        PortfolioInstrument pi = TestDataBuilder.createPortfolioInstrument(testPortfolio, usdStock, new BigDecimal("100"));
        Portfolio portfolio = Portfolio.builder().id(1L).name("Test").user(testUser)
                .portfolioInstruments(Arrays.asList(pi)).build();
        Holding holding = TestDataBuilder.createHolding(portfolio, usdStock, new BigDecimal("10"), new BigDecimal("140"));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(1L)).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(holding));
            // USD → KRW 1400 환산 스텁 (기본 항등 스텁을 덮어씀)
            when(fxConversionService.toKrwOrEmpty(any(), any(), any()))
                    .thenAnswer(inv -> Optional.of(((BigDecimal) inv.getArgument(0)).multiply(new BigDecimal("1400"))));

            RebalancingOutput result = rebalancingService.calculateRebalancing(
                    RebalancingInput.builder().portfolioId(1L).build());

            // 10주 × 150 USD × 1400 = 2,100,000 KRW
            assertThat(result.getTotalInvestmentAmount()).isEqualByComparingTo("2100000.00");
            assertThat(result.getAmountCurrency()).isEqualTo("KRW");

            RebalancingOutput.RebalancingItem item = byTicker(result, "USD1");
            assertThat(item.getCurrentPrice()).isEqualByComparingTo("210000");
            assertThat(item.getTargetValue()).isEqualByComparingTo("2100000.00");
            assertThat(item.getAction()).isEqualTo("HOLD");
        }
    }

    @Test
    @DisplayName("같은 자산군의 종목 목표 50/50 대비 90/10 편차도 REBALANCE")
    void calculateRebalancing_SameAssetClass_UsesInstrumentTargets() {
        Instrument a = instrument(71L, "SAME_A", "100", AssetClass.STOCK);
        Instrument b = instrument(72L, "SAME_B", "100", AssetClass.STOCK);
        Portfolio portfolio = portfolioWithTargets(a, "50", b, "50");

        RebalancingOutput out = analyze(portfolio,
                holding(portfolio, a, "90"), holding(portfolio, b, "10"));

        assertThat(out.getAction()).isEqualTo("REBALANCE");
        assertThat(out.getBreaches()).isEmpty();
        assertThat(out.getAssetClassItems()).singleElement().satisfies(item -> {
            assertThat(item.isBreached()).isFalse();
            assertThat(item.getCurrentWeight()).isEqualByComparingTo("100");
        });
        assertThat(byTicker(out, "SAME_A").getAction()).isEqualTo("SELL");
        assertThat(byTicker(out, "SAME_A").getRequiredQuantity()).isEqualByComparingTo("40");
        assertThat(byTicker(out, "SAME_A").isBreached()).isTrue();
        assertThat(byTicker(out, "SAME_A").getAssetClassBreached()).isFalse();
        assertThat(byTicker(out, "SAME_B").getRequiredQuantity()).isEqualByComparingTo("40");
        assertThat(out.getComponentItems()).allSatisfy(item -> assertThat(item.isBreached()).isTrue());
        assertThat(out.isTradePlanAvailable()).isTrue();
        assertFundedBySales(out);
    }

    @Test
    @DisplayName("목표 0% 종목은 보유량 전부 매도하고 다른 종목의 목표에 배분")
    void calculateRebalancing_ZeroTarget_SellsEntireHolding() {
        Instrument a = instrument(71L, "EXIT", "100", AssetClass.STOCK);
        Instrument b = instrument(72L, "KEEP", "100", AssetClass.STOCK);
        Portfolio portfolio = portfolioWithTargets(a, "0", b, "100");

        RebalancingOutput out = analyze(portfolio,
                holding(portfolio, a, "15"), holding(portfolio, b, "5"));

        assertThat(byTicker(out, "EXIT").getRequiredQuantity()).isEqualByComparingTo("15");
        assertThat(byTicker(out, "EXIT").getAction()).isEqualTo("SELL");
        assertThat(byTicker(out, "KEEP").getRequiredQuantity()).isEqualByComparingTo("15");
        assertFundedBySales(out);
    }

    @Test
    @DisplayName("태그 100% 목표는 보유 묶음을 진단하며 태그 안의 종목 배분을 만들어내지 않는다")
    void calculateRebalancing_TagOnly_DiagnosesWithoutInventingTrades() {
        Tag tag = tag(81L, "장기투자", appleStock, googleStock);
        Portfolio portfolio = Portfolio.builder().id(1L).name("Tags").user(testUser)
                .portfolioTags(List.of(tagTarget(tag, "100"))).build();

        RebalancingOutput out = analyze(portfolio, holding(portfolio, appleStock, "20"));

        assertThat(out.getAction()).isEqualTo("HOLD");
        assertThat(out.getTotalInvestmentAmount()).isEqualByComparingTo("3000");
        assertThat(out.getItems()).isEmpty();
        assertThat(out.isTradePlanAvailable()).isFalse();
        assertThat(out.getTradePlanUnavailableReason()).contains("종목별 목표");
        assertThat(out.getComponentItems()).singleElement().satisfies(component -> {
            assertThat(component.getKind()).isEqualTo(ComponentType.TAG);
            assertThat(component.getName()).isEqualTo("장기투자");
            assertThat(component.getTargetWeight()).isEqualByComparingTo("100");
            assertThat(component.getCurrentWeight()).isEqualByComparingTo("100");
            assertThat(component.isBreached()).isFalse();
        });
    }

    @Test
    @DisplayName("태그와 종목을 합친 100% 목표를 진단하고 각각의 편차를 제공")
    void calculateRebalancing_MixedTagAndInstrument_DiagnosesBoth() {
        Tag tag = tag(81L, "주식묶음", appleStock);
        Portfolio portfolio = Portfolio.builder().id(1L).name("Mixed").user(testUser)
                .portfolioTags(List.of(tagTarget(tag, "50")))
                .portfolioInstruments(List.of(TestDataBuilder.createPortfolioInstrument(
                        testPortfolio, googleStock, new BigDecimal("50")))).build();

        RebalancingOutput out = analyze(portfolio,
                holding(portfolio, appleStock, "20"), holding(portfolio, googleStock, "1"));

        assertThat(out.getAction()).isEqualTo("REBALANCE");
        assertThat(out.isTradePlanAvailable()).isFalse();
        assertThat(out.getItems()).isEmpty();
        assertThat(out.getComponentItems()).hasSize(2).allSatisfy(component -> {
            assertThat(component.getTargetWeight()).isEqualByComparingTo("50");
            assertThat(component.getDeltaAbsWeight().abs()).isEqualByComparingTo("10");
            assertThat(component.isBreached()).isTrue();
            assertThat(component.isOverlapping()).isFalse();
        });
    }

    @Test
    @DisplayName("중첩 태그는 같은 보유액을 각 목표와 비교하고 중첩을 표시하며 거래를 생성하지 않는다")
    void calculateRebalancing_OverlappingTags_ReportsOverlapWithoutTrades() {
        Portfolio portfolio = Portfolio.builder().id(1L).name("Overlap").user(testUser)
                .portfolioTags(List.of(tagTarget(tag(81L, "미국", appleStock), "50"),
                        tagTarget(tag(82L, "기술", appleStock), "50"))).build();

        RebalancingOutput out = analyze(portfolio, holding(portfolio, appleStock, "20"));

        assertThat(out.getTotalInvestmentAmount()).isEqualByComparingTo("3000");
        assertThat(out.getAction()).isEqualTo("REBALANCE");
        assertThat(out.isTradePlanAvailable()).isFalse();
        assertThat(out.getItems()).isEmpty();
        assertThat(out.getComponentItems()).hasSize(2).allSatisfy(component -> {
            assertThat(component.getCurrentValue()).isEqualByComparingTo("3000");
            assertThat(component.getCurrentWeight()).isEqualByComparingTo("100");
            assertThat(component.isOverlapping()).isTrue();
        });
    }

    @Test
    @DisplayName("같은 종목을 반복 지정한 목표는 합산하여 거래를 한 번만 생성")
    void calculateRebalancing_DuplicateInstrumentTargets_AggregatesBeforeTrading() {
        Instrument a = instrument(71L, "REPEATED", "100", AssetClass.STOCK);
        Instrument b = instrument(72L, "OTHER", "100", AssetClass.STOCK);
        Portfolio portfolio = Portfolio.builder().id(1L).name("Repeated").user(testUser)
                .portfolioInstruments(List.of(
                        TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("25")),
                        TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal("25")),
                        TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal("50")))).build();

        RebalancingOutput out = analyze(portfolio, holding(portfolio, a, "90"), holding(portfolio, b, "10"));

        assertThat(out.getItems()).hasSize(2);
        assertThat(out.getComponentItems()).hasSize(2);
        assertThat(byTicker(out, "REPEATED").getTargetWeight()).isEqualByComparingTo("50");
        assertThat(byTicker(out, "REPEATED").getRequiredQuantity()).isEqualByComparingTo("40");
        assertFundedBySales(out);
    }

    @Test
    @DisplayName("태그의 미보유 종목 가격은 묶음의 현재 보유액 진단을 막지 않는다")
    void calculateRebalancing_UnheldTagMemberWithoutPrice_DoesNotInventMissingValue() {
        Instrument unheld = instrument(75L, "UNHELD", null, AssetClass.STOCK);
        Portfolio portfolio = Portfolio.builder().id(1L).name("Tag").user(testUser)
                .portfolioTags(List.of(tagTarget(tag(81L, "묶음", appleStock, unheld), "100"))).build();

        RebalancingOutput out = analyze(portfolio, holding(portfolio, appleStock, "20"));

        assertThat(out.getAction()).isEqualTo("HOLD");
        assertThat(out.getUnpricedInstruments()).isEmpty();
        assertThat(out.isTradePlanAvailable()).isFalse();
    }

    @Test
    @DisplayName("태그 안의 보유 종목 가격이 없으면 DATA_UNAVAILABLE이며 묶음 현재비중도 미확정")
    void calculateRebalancing_HeldTagMemberWithoutPrice_IsUnavailable() {
        Instrument unpriced = instrument(75L, "MISSING", null, AssetClass.STOCK);
        Portfolio portfolio = Portfolio.builder().id(1L).name("Tag").user(testUser)
                .portfolioTags(List.of(tagTarget(tag(81L, "묶음", appleStock, unpriced), "100"))).build();

        RebalancingOutput out = analyze(portfolio,
                holding(portfolio, appleStock, "20"), holding(portfolio, unpriced, "1"));

        assertThat(out.getAction()).isEqualTo("DATA_UNAVAILABLE");
        assertThat(out.getComponentItems()).singleElement().satisfies(component -> {
            assertThat(component.isPriced()).isFalse();
            assertThat(component.getCurrentValue()).isNull();
            assertThat(component.getCurrentWeight()).isNull();
        });
        assertThat(out.getItems()).isEmpty();
    }

    @Test
    @DisplayName("0 가격은 평가 불가로 처리하고 0으로 나누지 않는다")
    void calculateRebalancing_ZeroPrice_IsUnavailable() {
        Instrument zero = instrument(75L, "ZERO", "0", AssetClass.STOCK);
        Portfolio portfolio = portfolioWithTargets(appleStock, "50", zero, "50");

        RebalancingOutput out = analyze(portfolio,
                holding(portfolio, appleStock, "20"), holding(portfolio, zero, "1"));

        assertThat(out.getAction()).isEqualTo("DATA_UNAVAILABLE");
        assertThat(out.isTradePlanAvailable()).isFalse();
        assertThat(out.getUnpricedInstruments()).singleElement()
                .extracting(RebalancingOutput.UnpricedInstrument::getReason).isEqualTo("NO_PRICE");
    }

    private RebalancingOutput analyze(Portfolio portfolio, Holding... holdings) {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(portfolioRepository.findById(portfolio.getId())).thenReturn(Optional.of(portfolio));
            when(holdingRepository.findByPortfolio(portfolio)).thenReturn(Arrays.asList(holdings));
            return rebalancingService.calculateRebalancing(RebalancingInput.builder().portfolioId(portfolio.getId()).build());
        }
    }

    private Portfolio portfolioWithTargets(Instrument a, String weightA, Instrument b, String weightB) {
        return Portfolio.builder().id(1L).name("Targets").user(testUser)
                .portfolioInstruments(List.of(
                        TestDataBuilder.createPortfolioInstrument(testPortfolio, a, new BigDecimal(weightA)),
                        TestDataBuilder.createPortfolioInstrument(testPortfolio, b, new BigDecimal(weightB)))).build();
    }

    private static Instrument instrument(Long id, String ticker, String price, AssetClass assetClass) {
        return Instrument.builder().id(id).ticker(ticker).name(ticker)
                .currentPrice(price == null ? null : new BigDecimal(price))
                .country("US").market("NASDAQ")
                .currency(com.portket.app.constant.Currency.USD).assetClass(assetClass).build();
    }

    private static Holding holding(Portfolio portfolio, Instrument instrument, String quantity) {
        return TestDataBuilder.createHolding(portfolio, instrument, new BigDecimal(quantity), BigDecimal.ONE);
    }

    private static Tag tag(Long id, String name, Instrument... instruments) {
        Tag tag = Tag.builder().id(id).name(name).build();
        tag.addInstrumentTags(Arrays.stream(instruments)
                .<InstrumentTag>map(instrument -> InstrumentTag.builder().tag(tag).instrument(instrument).build()).toList());
        return tag;
    }

    private static PortfolioTag tagTarget(Tag tag, String weight) {
        return PortfolioTag.builder().tag(tag).weight(new BigDecimal(weight)).build();
    }

    private static void assertFundedBySales(RebalancingOutput out) {
        BigDecimal sales = out.getItems().stream().filter(item -> "SELL".equals(item.getAction()))
                .map(RebalancingOutput.RebalancingItem::getRequiredValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal purchases = out.getItems().stream().filter(item -> "BUY".equals(item.getAction()))
                .map(RebalancingOutput.RebalancingItem::getRequiredValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(purchases).isLessThanOrEqualTo(sales);
        assertThat(out.getTotalCost()).isEqualByComparingTo(purchases);
        out.getItems().stream().filter(item -> "SELL".equals(item.getAction())).forEach(item ->
                assertThat(item.getRequiredQuantity()).isLessThanOrEqualTo(item.getCurrentQuantity()));
    }

    private RebalancingOutput.RebalancingItem byTicker(RebalancingOutput out, String ticker) {
        return out.getItems().stream()
                .filter(i -> ticker.equals(i.getTicker()))
                .findFirst().orElseThrow();
    }
}
