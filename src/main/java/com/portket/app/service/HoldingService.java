package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.*;
import com.portket.app.dto.HoldingInput;
import com.portket.app.dto.HoldingListInqOutput;
import com.portket.app.dto.HoldingListInquirySubOutput;
import com.portket.app.dto.record.EvaluatedHolding;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.finder.PortfolioFinder;
import com.portket.app.repository.HoldingRepository;
import com.portket.util.finance.FinancialCalculator;
import com.portket.app.dto.record.UpdateResult;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class HoldingService {

    private final InstrumentFinder instrumentFinder;
    private final PortfolioFinder portfolioFinder;
    private final HoldingRepository holdingRepository;
    private final HoldingFinder holdingFinder;
    private final FxConversionService fxConversionService;
    private final HoldingPriceMetricsService priceMetricsService;

    @Transactional(readOnly = true)
    public HoldingListInqOutput list(String name) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioFinder.validOwner(name, user);
        List<Holding> holdings = holdingFinder.getListByPortfolio(portfolio);
        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMapForHoldings(holdings);
        List<EvaluatedHolding> evaluations = holdings.stream()
                .map(holding -> evaluate(holding, fxMap))
                .toList();

        // 금액은 같은 통화로 환산한 뒤 합한다. 한 종목이라도 환산 불가하면 합계도 미확정이다.
        BigDecimal overallUsd = sumKnown(evaluations, EvaluatedHolding::evaluatedUsd);
        BigDecimal overallKrw = sumKnown(evaluations, EvaluatedHolding::evaluatedKrw);
        BigDecimal totalCostUsd = sumKnown(evaluations, EvaluatedHolding::costUsd);
        BigDecimal totalCostKrw = sumKnown(evaluations, EvaluatedHolding::costKrw);
        BigDecimal overallProfitUsd = overallUsd == null || totalCostUsd == null
                ? null : overallUsd.subtract(totalCostUsd);
        BigDecimal overallProfitRatio = overallKrw == null || totalCostKrw == null
                ? null : profitPercent(overallKrw, totalCostKrw);

        List<HoldingListInquirySubOutput> subOutputs = evaluations.stream().map(e -> {
            Instrument instr = e.holding().getInstrument();
            BigDecimal weight = overallKrw == null ? null : BigDecimal.ZERO;
            if (overallKrw != null && overallKrw.signum() > 0) {
                weight = e.evaluatedKrw().multiply(BigDecimal.valueOf(100))
                        .divide(overallKrw, 2, RoundingMode.HALF_UP);
            }
            boolean hasPriceData = instr.getCurrentPrice() != null && instr.getCurrentPrice().signum() > 0;
            return HoldingListInquirySubOutput.builder()
                    .name(instr.getName())
                    .ticker(instr.getTicker())
                    .country(instr.getCountry())
                    .market(instr.getMarket())
                    .currency(instr.getCurrency())
                    .assetClass(instr.getAssetClass())
                    .dailyChangePct(priceMetricsService.calcDailyChangePct(instr))
                    .ytdReturnPct(priceMetricsService.calcYtdReturnPct(instr))
                    .currentPrice(instr.getCurrentPrice())
                    .quantity(e.holding().getQuantity())
                    .averagePrice(e.holding().getAveragePrice())
                    .totalAmount(e.totalAmount())
                    .evaluatedAmountUsd(e.evaluatedUsd())
                    .evaluatedAmountKrw(e.evaluatedKrw())
                    .profitRatio(e.profitRatio())
                    .profitAmount(e.profitAmount())
                    .weight(weight)
                    .priceUpdatedAt(instr.getUpdatedAt())
                    .priceAvailable(hasPriceData)
                    .valuationComplete(e.evaluatedKrw() != null)
                    .valuationReason(e.valuationReason())
                    .build();
        }).toList();

        Instant latestPriceUpdate = subOutputs.stream()
                .map(HoldingListInquirySubOutput::getPriceUpdatedAt)
                .filter(Objects::nonNull)
                .max(Instant::compareTo)
                .orElse(null);

        return HoldingListInqOutput.builder()
                .portfolioName(portfolio.getName())
                .totalAmountKrw(overallKrw)
                .totalAmountUsd(overallUsd)
                .usdEvaluatedProfit(overallProfitUsd)
                .profitRatio(overallProfitRatio)
                .valuationComplete(overallKrw != null)
                .priceUpdatedAt(latestPriceUpdate)
                .data(subOutputs)
                .build();
    }

    private EvaluatedHolding evaluate(Holding holding, Map<String, ExchangeRate> fxMap) {
        BigDecimal quantity = holding.getQuantity();
        // 청산된 종목의 옛 가격 결측은 현재 보유 평가를 막지 않는다.
        if (quantity.signum() == 0) {
            return new EvaluatedHolding(holding, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null);
        }
        Instrument instrument = holding.getInstrument();
        Currency currency = instrument.getCurrency();
        BigDecimal price = instrument.getCurrentPrice();
        BigDecimal averagePrice = holding.getAveragePrice() == null ? BigDecimal.ZERO : holding.getAveragePrice();
        BigDecimal cost = quantity.multiply(averagePrice);
        BigDecimal costUsd = fxConversionService.toUsdOrEmpty(cost, currency, fxMap)
                .map(value -> value.setScale(2, RoundingMode.HALF_UP)).orElse(null);
        BigDecimal costKrw = fxConversionService.toKrwOrEmpty(cost, currency, fxMap).orElse(null);
        if (price == null || price.signum() <= 0) {
            return new EvaluatedHolding(holding, null, null, null, null, null,
                    costUsd, costKrw, "NO_PRICE");
        }
        BigDecimal amount = quantity.multiply(price);
        BigDecimal usd = fxConversionService.toUsdOrEmpty(amount, currency, fxMap)
                .map(value -> value.setScale(2, RoundingMode.HALF_UP)).orElse(null);
        BigDecimal krw = fxConversionService.toKrwOrEmpty(amount, currency, fxMap).orElse(null);
        return new EvaluatedHolding(holding, amount, usd, krw, amount.subtract(cost),
                profitPercent(amount, cost), costUsd, costKrw, krw == null ? "NO_FX" : null);
    }

    private BigDecimal sumKnown(List<EvaluatedHolding> evaluations,
                                Function<EvaluatedHolding, BigDecimal> amount) {
        BigDecimal total = BigDecimal.ZERO;
        for (EvaluatedHolding evaluation : evaluations) {
            BigDecimal value = amount.apply(evaluation);
            if (value == null) return null;
            total = total.add(value);
        }
        return total;
    }

    private BigDecimal profitPercent(BigDecimal value, BigDecimal cost) {
        if (cost.signum() == 0) return BigDecimal.ZERO;
        return value.subtract(cost).multiply(BigDecimal.valueOf(100))
                .divide(cost, 2, RoundingMode.HALF_UP);
    }

    @Transactional
    public void save(HoldingInput input) {
        save(input, SecurityUtils.getCurrentUserOrThrow());
    }

    @Transactional
    public void save(HoldingInput input, User user) {
        Objects.requireNonNull(user, "user is required");
        Portfolio portfolio = portfolioFinder.validOwner(input.getPortfolioName(), user);
        Instrument instrument = instrumentFinder.validTicker(input.getTicker());

        Holding holding = holdingFinder.getHoldingOrNullByPortfolioAndInstrument(portfolio, instrument);

        if (holding == null) {
            UpdateResult result = FinancialCalculator.updateBalance(
                    BigDecimal.ZERO, BigDecimal.ZERO,
                    input.getQuantity(), input.getAveragePrice(), input.getTransactionType());
            if (result.quantity().signum() == 0) return;
            holding = Holding.builder()
                    .portfolio(portfolio)
                    .instrument(instrument)
                    .quantity(result.quantity())
                    .averagePrice(result.averagePrice())
                    .weight(BigDecimal.ZERO)
                    .build();

            holdingRepository.save(holding);
        } else {
            UpdateResult result = FinancialCalculator.updateBalance(
                    holding.getQuantity(), holding.getAveragePrice(),
                    input.getQuantity(), input.getAveragePrice(),
                    input.getTransactionType()
            );

            holding.changeQuantityAndAveragePrice(result.quantity(), result.averagePrice());
        }

        recalculateWeight(portfolio);
    }

    /**
     * 포트폴리오별 홀딩 종목 비중 재계산 로직이다.
     * 홀딩은 포트폴리오의 "현재" 상태를 기록하는 엔티티라 주기적으로 배치를 돌려야 한다.
     * @param portfolio
     */
    @Transactional
    public void recalculateWeight(Portfolio portfolio) {

        List<Holding> holdings = holdingFinder.getListByPortfolio(portfolio);

        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMapForHoldings(holdings);
        List<EvaluatedHolding> evaluations = holdings.stream().map(h -> evaluate(h, fxMap)).toList();
        BigDecimal totalValue = sumKnown(evaluations, EvaluatedHolding::evaluatedKrw);

        // 가격/환율이 빠진 상태에서는 잘못된 비중으로 저장된 값을 덮어쓰지 않는다.
        // 조회 응답은 valuationComplete=false와 null 비중으로 별도 표시한다.
        if (totalValue == null) return;
        for (EvaluatedHolding evaluation : evaluations) {
            BigDecimal weight = totalValue.signum() == 0 ? BigDecimal.ZERO
                    : evaluation.evaluatedKrw().multiply(BigDecimal.valueOf(100))
                        .divide(totalValue, 2, RoundingMode.HALF_UP);
            evaluation.holding().changeWeight(weight);
        }
    }
}
