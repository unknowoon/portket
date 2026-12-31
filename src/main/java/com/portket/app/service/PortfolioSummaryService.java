package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.domain.ExchangeRate;
import com.portket.app.domain.Goal;
import com.portket.app.domain.Holding;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.AllocationAxis;
import com.portket.app.dto.HoldingAllocationOutput;
import com.portket.app.dto.PortfolioSummaryOutput;
import com.portket.app.dto.ValuationIssue;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.repository.GoalRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class PortfolioSummaryService {

    private final PortfolioRepository portfolioRepository;
    private final HoldingFinder holdingFinder;
    private final HoldingAllocationService holdingAllocationService;
    private final GoalRepository goalRepository;
    private final GoalService goalService;
    private final FxConversionService fxConversionService;

    @Transactional(readOnly = true)
    public PortfolioSummaryOutput summarize() {
        User user = SecurityUtils.getCurrentUserOrThrow();
        List<Portfolio> portfolios = portfolioRepository.findByUser(user);

        List<Holding> allHoldings = new ArrayList<>();
        for (Portfolio p : portfolios) {
            allHoldings.addAll(holdingFinder.getListByPortfolio(p));
        }
        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMapForHoldings(allHoldings);

        BigDecimal totalValue = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        Set<Long> instrumentIds = new HashSet<>();
        List<ValuationIssue> missingData = new ArrayList<>();

        for (Holding h : allHoldings) {
            if (h.getQuantity().signum() == 0) continue;
            BigDecimal price = h.getInstrument().getCurrentPrice();
            BigDecimal qty = h.getQuantity();
            instrumentIds.add(h.getInstrument().getId());
            if (price == null || price.signum() <= 0) {
                missingData.add(new ValuationIssue(h.getInstrument().getId(),
                        h.getInstrument().getTicker(), "NO_PRICE"));
                continue;
            }
            Optional<BigDecimal> value = h.getInstrument().getCurrency() == null
                    ? Optional.empty()
                    : fxConversionService.toKrwOrEmpty(qty.multiply(price), h.getInstrument().getCurrency(), fxMap);
            Optional<BigDecimal> cost = h.getInstrument().getCurrency() == null
                    ? Optional.empty()
                    : fxConversionService.toKrwOrEmpty(qty.multiply(h.getAveragePrice()),
                            h.getInstrument().getCurrency(), fxMap);
            if (value.isEmpty() || cost.isEmpty()) {
                missingData.add(new ValuationIssue(h.getInstrument().getId(),
                        h.getInstrument().getTicker(), "NO_FX"));
                continue;
            }
            totalValue = totalValue.add(value.get());
            totalCost = totalCost.add(cost.get());
        }

        boolean complete = missingData.isEmpty();
        BigDecimal totalGain = complete ? totalValue.subtract(totalCost) : null;
        BigDecimal totalGainPct = !complete || totalCost.signum() == 0
                ? null
                : totalGain.multiply(BigDecimal.valueOf(100))
                    .divide(totalCost, 2, RoundingMode.HALF_UP);

        HoldingAllocationOutput allocation = holdingAllocationService.getAllocation(AllocationAxis.ASSET_CLASS);

        PortfolioSummaryOutput.GoalSummary goalSummary = goalRepository.findByUserId(user.getId())
                .map(this::toGoalSummary)
                .orElse(null);

        return PortfolioSummaryOutput.builder()
                .portfolioCount(portfolios.size())
                .instrumentCount(instrumentIds.size())
                .totalValue(complete ? totalValue : null)
                .totalCost(complete ? totalCost : null)
                .totalGain(totalGain)
                .totalGainPct(totalGainPct)
                .assetClassAllocation(allocation.getItems())
                .goal(goalSummary)
                .valuationComplete(complete)
                .missingData(missingData.stream().distinct().toList())
                .build();
    }

    private PortfolioSummaryOutput.GoalSummary toGoalSummary(Goal goal) {
        Map<AssetClass, BigDecimal> parsed = goalService.parseAllocation(goal.getTargetAllocation());
        return PortfolioSummaryOutput.GoalSummary.builder()
                .targetAllocation(parsed)
                .horizonMonths(goal.getHorizonMonths())
                .build();
    }
}
