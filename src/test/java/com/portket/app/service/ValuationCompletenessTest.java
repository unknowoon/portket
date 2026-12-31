package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.domain.*;
import com.portket.app.dto.AllocationAxis;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.repository.*;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ValuationCompletenessTest {
    private final PortfolioRepository portfolios = mock(PortfolioRepository.class);
    private final HoldingFinder holdings = mock(HoldingFinder.class);
    private final ExchangeRateRepository exchangeRates = mock(ExchangeRateRepository.class);
    private final GoalRepository goals = mock(GoalRepository.class);
    private final GoalService goalService = mock(GoalService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final FxConversionService fx = new FxConversionService(exchangeRates);
    private final HoldingAllocationService allocation = new HoldingAllocationService(portfolios, holdings, fx);
    private final PortfolioSummaryService summary = new PortfolioSummaryService(
            portfolios, holdings, allocation, goals, goalService, fx);
    private final GoalRebalancingService rebalance = new GoalRebalancingService(goalService, allocation, notifications);
    private final User user = User.builder().id(1L).build();
    private final Portfolio portfolio = Portfolio.builder().id(1L).user(user).name("장기").build();
    private MockedStatic<SecurityUtils> security;

    @BeforeEach
    void setUp() {
        security = mockStatic(SecurityUtils.class);
        security.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
        when(portfolios.findByUser(user)).thenReturn(List.of(portfolio));
        when(goals.findByUserId(user.getId())).thenReturn(Optional.empty());
        when(goalService.getCurrentGoal()).thenReturn(Goal.builder().horizonMonths(60).targetAllocation("{}").build());
        when(goalService.parseAllocation("{}")).thenReturn(Map.of(AssetClass.STOCK, BigDecimal.ONE));
        when(exchangeRates.findByCurrencyPairInAndRateDateLessThanEqualOrderByRateDateDesc(any(), any()))
                .thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    @Test
    @DisplayName("가격 누락 시 부분 합계를 총액으로 내보내거나 유지·조정을 권하지 않는다")
    void missingPriceBlocksTotalAndDecision() {
        when(holdings.getListByPortfolio(portfolio)).thenReturn(List.of(
                holding(1L, Currency.KRW, "100", "2"), holding(2L, Currency.KRW, null, "1")));

        var allocationResult = allocation.getAllocation(AllocationAxis.ASSET_CLASS);
        var summaryResult = summary.summarize();
        var decision = rebalance.analyzeAndNotify();

        assertThat(allocationResult.isValuationComplete()).isFalse();
        assertThat(allocationResult.getTotalValue()).isNull();
        assertThat(allocationResult.getItems().get(0).getWeight()).isNull();
        assertThat(allocationResult.getMissingData().get(0).reason()).isEqualTo("NO_PRICE");
        assertThat(summaryResult.getTotalValue()).isNull();
        assertThat(summaryResult.getTotalGain()).isNull();
        assertThat(summaryResult.getTotalGainPct()).isNull();
        assertThat(decision.getOverallAction()).isEqualTo("DATA_UNAVAILABLE");
        assertThat(decision.getItems()).isEmpty();
        verifyNoInteractions(notifications);
    }

    @Test
    @DisplayName("환율 누락을 보유 없음이나 0원으로 해석하지 않는다")
    void missingFxIsNotZero() {
        when(holdings.getListByPortfolio(portfolio)).thenReturn(List.of(holding(1L, Currency.USD, "100", "2")));

        assertThat(summary.summarize().getTotalValue()).isNull();
        assertThat(allocation.getAllocation(AllocationAxis.ASSET_CLASS).getMissingData().get(0).reason()).isEqualTo("NO_FX");
        assertThat(rebalance.analyze().getOverallAction()).isEqualTo("DATA_UNAVAILABLE");
    }

    @Test
    @DisplayName("전량 매도된 종목의 가격 누락은 현재 보유 평가를 막지 않는다")
    void zeroQuantityDoesNotMakeValuationIncomplete() {
        when(holdings.getListByPortfolio(portfolio)).thenReturn(List.of(
                holding(1L, Currency.KRW, "100", "2"), holding(2L, Currency.KRW, null, "0")));

        assertThat(summary.summarize().getTotalValue()).isEqualByComparingTo("200");
        assertThat(allocation.getAllocation(AllocationAxis.ASSET_CLASS).isValuationComplete()).isTrue();
        assertThat(rebalance.analyze().getOverallAction()).isEqualTo("HOLD");
    }

    private Holding holding(Long id, Currency currency, String price, String quantity) {
        Instrument instrument = Instrument.builder().id(id).ticker("TEST" + id).currency(currency)
                .assetClass(AssetClass.STOCK).currentPrice(price == null ? null : new BigDecimal(price)).build();
        return Holding.builder().portfolio(portfolio).instrument(instrument).quantity(new BigDecimal(quantity))
                .averagePrice(BigDecimal.TEN).build();
    }
}
