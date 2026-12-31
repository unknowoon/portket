package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.ComponentType;
import com.portket.app.constant.Currency;
import com.portket.app.domain.*;
import com.portket.app.dto.RebalancingInput;
import com.portket.app.dto.RebalancingOutput;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.RebalancePolicyRepository;
import com.portket.app.service.support.RebalanceBands;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 사용자가 저장한 종목·태그 목표를 KRW 평가액과 비교한다.
 * 종목 목표는 개별 편차와 자산군 합산 편차 모두에 이중 밴드를 적용한다.
 * 태그는 묶음의 목표만 정의하므로 내부 종목 비중을 임의로 만들지 않는다.
 * 가격/환율이 부족하면 DATA_UNAVAILABLE 을 반환하고 거래를 제안하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RebalancingService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal WEIGHT_SUM_TOLERANCE_PCT = new BigDecimal("0.01");

    private final PortfolioRepository portfolioRepository;
    private final HoldingRepository holdingRepository;
    private final RebalancePolicyRepository policyRepository;
    private final FxConversionService fxConversionService;

    @Transactional(readOnly = true)
    public RebalancingOutput calculateRebalancing(RebalancingInput input) {
        User currentUser = SecurityUtils.getCurrentUserOrThrow();
        Portfolio portfolio = portfolioRepository.findById(input.getPortfolioId())
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "포트폴리오를 찾을 수 없습니다."));
        if (!portfolio.getUser().getId().equals(currentUser.getId())) {
            throw new BizException(ErrorCode.NOT_FOUND, "포트폴리오를 찾을 수 없습니다.");
        }

        List<Target> targets = targets(portfolio);
        if (targets.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_REQUEST, "포트폴리오에 설정된 목표가 없습니다.");
        }
        BigDecimal totalWeight = targets.stream().map(Target::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalWeight.subtract(HUNDRED).abs().compareTo(WEIGHT_SUM_TOLERANCE_PCT) > 0) {
            throw new BizException(ErrorCode.INVALID_REQUEST, "포트폴리오의 목표 비중 합계가 100%가 아닙니다.");
        }

        List<Holding> holdings = holdingRepository.findByPortfolio(portfolio);
        Map<Long, Instrument> instruments = new LinkedHashMap<>();
        targets.forEach(t -> t.instruments.forEach(i -> instruments.putIfAbsent(i.getId(), i)));
        List<String> undefinedTickers = holdings.stream()
                .filter(h -> h.getQuantity().signum() > 0 && !instruments.containsKey(h.getInstrument().getId()))
                .map(h -> h.getInstrument().getTicker()).distinct().toList();
        if (!undefinedTickers.isEmpty()) {
            throw new BizException(ErrorCode.REBALANCE_UNDEFINED_HOLDING,
                    "목표에 정의되지 않은 보유 종목: " + String.join(", ", undefinedTickers));
        }

        Map<Long, BigDecimal> quantities = new LinkedHashMap<>();
        holdings.forEach(h -> quantities.merge(h.getInstrument().getId(), h.getQuantity(), BigDecimal::add));
        boolean hasTags = targets.stream().anyMatch(t -> t.kind == ComponentType.TAG);

        // 태그 진단에는 미보유 종목의 가격이 필요하지 않다. 직접 지정한 종목은 매수 단가도 필요하다.
        Map<Long, Instrument> instrumentsToPrice = new LinkedHashMap<>();
        targets.stream().filter(t -> t.kind == ComponentType.INSTRUMENT)
                .forEach(t -> t.instruments.forEach(i -> instrumentsToPrice.put(i.getId(), i)));
        holdings.stream().filter(h -> h.getQuantity().signum() > 0)
                .forEach(h -> instrumentsToPrice.put(h.getInstrument().getId(), h.getInstrument()));
        Set<Currency> currencies = instrumentsToPrice.values().stream().map(Instrument::getCurrency)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMap(currencies);
        Map<Long, BigDecimal> prices = new LinkedHashMap<>();
        List<RebalancingOutput.UnpricedInstrument> unpriced = new ArrayList<>();
        for (Instrument instrument : instrumentsToPrice.values()) {
            String reason = null;
            if (instrument.getCurrentPrice() == null || instrument.getCurrentPrice().signum() <= 0) {
                reason = "NO_PRICE";
            } else {
                Optional<BigDecimal> price = instrument.getCurrency() == null ? Optional.empty()
                        : fxConversionService.toKrwOrEmpty(instrument.getCurrentPrice(), instrument.getCurrency(), fxMap);
                if (price.isEmpty() || price.get().signum() <= 0) {
                    reason = "NO_FX";
                } else {
                    prices.put(instrument.getId(), price.get());
                }
            }
            if (reason != null) {
                unpriced.add(RebalancingOutput.UnpricedInstrument.builder().instrumentId(instrument.getId())
                        .ticker(instrument.getTicker()).reason(reason).build());
            }
        }

        Map<Long, BigDecimal> values = new LinkedHashMap<>();
        prices.forEach((id, price) -> values.put(id,
                quantities.getOrDefault(id, BigDecimal.ZERO).multiply(price).setScale(2, RoundingMode.HALF_UP)));
        BigDecimal nav = values.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        boolean dataAvailable = unpriced.isEmpty() && nav.signum() > 0;
        RebalancePolicy policy = policyRepository.findByPortfolioId(portfolio.getId()).orElse(null);
        BigDecimal tauAbs = policy == null ? RebalanceBands.DEFAULT_TAU_ABS : policy.getTargetBand();
        BigDecimal tauRel = policy == null ? RebalanceBands.DEFAULT_TAU_REL : policy.getDriftThreshold();

        Map<Long, Long> memberships = targets.stream().flatMap(t -> t.instruments.stream())
                .collect(Collectors.groupingBy(Instrument::getId, Collectors.counting()));
        List<RebalancingOutput.ComponentItem> components = new ArrayList<>();
        for (Target target : targets) {
            boolean priced = target.instruments.stream().allMatch(i ->
                    !instrumentsToPrice.containsKey(i.getId()) || prices.containsKey(i.getId()));
            BigDecimal currentValue = priced ? target.instruments.stream()
                    .map(i -> values.getOrDefault(i.getId(), BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add) : null;
            BigDecimal currentWeight = dataAvailable ? percent(currentValue, nav) : null;
            BigDecimal dAbs = dataAvailable ? currentWeight.subtract(target.weight) : null;
            BigDecimal dRel = dataAvailable ? relative(dAbs, target.weight) : null;
            BigDecimal targetValue = dataAvailable ? nav.multiply(target.weight).divide(HUNDRED, 2, RoundingMode.HALF_UP) : null;
            components.add(RebalancingOutput.ComponentItem.builder()
                    .kind(target.kind).name(target.name).targetWeight(target.weight)
                    .currentWeight(currentWeight).deltaAbsWeight(dAbs).deltaRelWeight(dRel)
                    .targetValue(targetValue).currentValue(currentValue)
                    .deltaValue(dataAvailable ? targetValue.subtract(currentValue) : null)
                    .breached(dataAvailable && RebalanceBands.breached(dAbs, dRel, currentValue, tauAbs, tauRel))
                    .overlapping(target.instruments.stream().anyMatch(i -> memberships.get(i.getId()) > 1))
                    .priced(priced).build());
        }

        // 태그 목표로부터 자산군 또는 내부 종목의 목표 비중을 추정하지 않는다.
        Map<AssetClass, ClassDraft> classes = new LinkedHashMap<>();
        if (!hasTags && dataAvailable) {
            for (Target target : targets) {
                Instrument instrument = target.instruments.get(0);
                ClassDraft draft = classes.computeIfAbsent(instrument.getAssetClass(), ClassDraft::new);
                draft.targetWeight = draft.targetWeight.add(target.weight.multiply(HUNDRED).divide(totalWeight, 8, RoundingMode.HALF_UP));
                draft.currentValue = draft.currentValue.add(values.get(instrument.getId()));
            }
            classes.values().forEach(d -> d.calculate(nav, tauAbs, tauRel));
        }
        boolean rebalance = dataAvailable && (components.stream().anyMatch(RebalancingOutput.ComponentItem::isBreached)
                || classes.values().stream().anyMatch(d -> d.breached));
        boolean tradePlanAvailable = dataAvailable && !hasTags;
        String unavailableReason = !unpriced.isEmpty() ? "가격 또는 환율이 누락되어 목표 편차와 매매 수량을 확정할 수 없습니다."
                : nav.signum() == 0 ? "평가 가능한 보유 자산이 없어 목표 편차와 매매 수량을 계산할 수 없습니다."
                : hasTags ? "태그 안의 종목별 목표 비중이 정해져 있지 않습니다. 종목별 목표를 설정하면 매매 수량을 계산할 수 있습니다."
                : null;

        List<RebalancingOutput.RebalancingItem> items = new ArrayList<>();
        if (!hasTags) {
            for (Target target : targets) {
                Instrument instrument = target.instruments.get(0);
                Long id = instrument.getId();
                BigDecimal price = prices.get(id);
                BigDecimal quantity = quantities.getOrDefault(id, BigDecimal.ZERO);
                BigDecimal currentValue = values.get(id);
                BigDecimal effectiveWeight = target.weight.multiply(HUNDRED).divide(totalWeight, 8, RoundingMode.HALF_UP);
                BigDecimal currentWeight = dataAvailable ? percent(currentValue, nav) : null;
                BigDecimal dAbs = dataAvailable ? currentWeight.subtract(effectiveWeight.setScale(2, RoundingMode.HALF_UP)) : null;
                BigDecimal dRel = dataAvailable ? relative(dAbs, effectiveWeight) : null;
                BigDecimal targetValue = dataAvailable ? nav.multiply(effectiveWeight).divide(HUNDRED, 2, RoundingMode.HALF_UP) : null;
                ClassDraft assetClass = classes.get(instrument.getAssetClass());
                BigDecimal required = rebalance ? targetValue.subtract(currentValue).divide(price, 4, RoundingMode.DOWN)
                        : BigDecimal.ZERO.setScale(4);
                if (required.signum() < 0) required = required.abs().min(quantity).negate();
                String action = required.signum() > 0 ? "BUY" : required.signum() < 0 ? "SELL" : "HOLD";
                items.add(RebalancingOutput.RebalancingItem.builder()
                        .instrumentId(id).ticker(instrument.getTicker()).instrumentName(instrument.getName())
                        .assetClass(instrument.getAssetClass())
                        .alpha(assetClass != null && assetClass.targetWeight.signum() > 0
                                ? effectiveWeight.multiply(HUNDRED).divide(assetClass.targetWeight, 2, RoundingMode.HALF_UP) : null)
                        .targetWeight(target.weight).effectiveTargetWeight(dataAvailable ? effectiveWeight.setScale(2, RoundingMode.HALF_UP) : null)
                        .currentWeight(currentWeight).deltaAbsWeight(dAbs).deltaRelWeight(dRel)
                        .targetValue(targetValue).currentValue(currentValue).currentQuantity(quantity).currentPrice(price)
                        .requiredQuantity(required.abs()).requiredValue(price == null ? null
                                : required.abs().multiply(price).setScale(2, "SELL".equals(action) ? RoundingMode.DOWN : RoundingMode.CEILING))
                        .action(action).breached(dataAvailable && RebalanceBands.breached(dAbs, dRel, currentValue, tauAbs, tauRel))
                        .assetClassBreached(assetClass != null && assetClass.breached).priced(price != null).build());
            }
        }
        fundPurchasesFromSales(items);
        BigDecimal totalCost = items.stream().filter(i -> "BUY".equals(i.getAction()))
                .map(RebalancingOutput.RebalancingItem::getRequiredValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<RebalancingOutput.AssetClassItem> classItems = classes.values().stream()
                .map(d -> d.toOutput(nav, rebalance)).toList();

        return RebalancingOutput.builder().portfolioId(portfolio.getId()).portfolioName(portfolio.getName())
                .totalInvestmentAmount(nav).action(!dataAvailable ? "DATA_UNAVAILABLE" : rebalance ? "REBALANCE" : "HOLD")
                .breaches(classes.values().stream().filter(d -> d.breached).map(d -> d.assetClass.name()).toList())
                .appliedTauAbs(tauAbs).appliedTauRel(tauRel).assetClassItems(classItems).items(items)
                .componentItems(components).tradePlanAvailable(tradePlanAvailable).tradePlanUnavailableReason(unavailableReason)
                .totalCost(totalCost.setScale(2)).amountCurrency("KRW").targetsRenormalized(false)
                .unpricedInstruments(unpriced).asOf(Instant.now()).build();
    }

    private static List<Target> targets(Portfolio portfolio) {
        Map<String, Target> targets = new LinkedHashMap<>();
        for (PortfolioInstrument component : portfolio.getPortfolioInstruments()) {
            Instrument instrument = component.getInstrument();
            mergeTarget(targets, "INSTRUMENT:" + instrument.getId(), ComponentType.INSTRUMENT,
                    instrument.getTicker(), component.getWeight(), List.of(instrument));
        }
        for (PortfolioTag component : portfolio.getPortfolioTags()) {
            Tag tag = component.getTag();
            Map<Long, Instrument> members = new LinkedHashMap<>();
            if (tag.getInstrumentTags() != null) {
                tag.getInstrumentTags().forEach(link -> members.put(link.getInstrument().getId(), link.getInstrument()));
            }
            mergeTarget(targets, "TAG:" + tag.getId(), ComponentType.TAG, tag.getName(),
                    component.getWeight(), new ArrayList<>(members.values()));
        }
        return new ArrayList<>(targets.values());
    }

    private static void mergeTarget(Map<String, Target> targets, String key, ComponentType kind, String name,
                                    BigDecimal weight, List<Instrument> instruments) {
        if (weight == null || weight.signum() < 0 || weight.compareTo(HUNDRED) > 0) {
            throw new BizException(ErrorCode.INVALID_REQUEST, "목표 비중은 0~100%여야 합니다.");
        }
        Target previous = targets.get(key);
        targets.put(key, new Target(kind, name, previous == null ? weight : previous.weight.add(weight), instruments));
    }

    /** 수량 절사·매도 제한 이후 확정된 매도대금 안에서만 매수한다. 수수료·세금은 포함하지 않는다. */
    private static void fundPurchasesFromSales(List<RebalancingOutput.RebalancingItem> items) {
        BigDecimal proceeds = items.stream().filter(i -> "SELL".equals(i.getAction()))
                .map(RebalancingOutput.RebalancingItem::getRequiredValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal desiredCost = items.stream().filter(i -> "BUY".equals(i.getAction()))
                .map(RebalancingOutput.RebalancingItem::getRequiredValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal factor = desiredCost.compareTo(proceeds) > 0
                ? proceeds.divide(desiredCost, 18, RoundingMode.DOWN) : BigDecimal.ONE;
        BigDecimal remaining = proceeds;
        for (RebalancingOutput.RebalancingItem item : items) {
            if (!"BUY".equals(item.getAction())) continue;
            BigDecimal quantity = item.getRequiredQuantity().multiply(factor).setScale(4, RoundingMode.DOWN);
            BigDecimal cost = quantity.multiply(item.getCurrentPrice()).setScale(2, RoundingMode.CEILING);
            if (cost.compareTo(remaining) > 0) {
                quantity = remaining.divide(item.getCurrentPrice(), 4, RoundingMode.DOWN);
                cost = quantity.multiply(item.getCurrentPrice()).setScale(2, RoundingMode.CEILING);
            }
            item.setRequiredQuantity(quantity);
            item.setRequiredValue(cost);
            if (quantity.signum() == 0) item.setAction("HOLD");
            remaining = remaining.subtract(cost);
        }
    }

    private static BigDecimal percent(BigDecimal value, BigDecimal total) {
        return value.multiply(HUNDRED).divide(total, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal relative(BigDecimal delta, BigDecimal target) {
        return target.signum() > 0 ? delta.multiply(HUNDRED).divide(target, 2, RoundingMode.HALF_UP) : null;
    }

    private record Target(ComponentType kind, String name, BigDecimal weight, List<Instrument> instruments) {}

    private static final class ClassDraft {
        private final AssetClass assetClass;
        private BigDecimal targetWeight = BigDecimal.ZERO;
        private BigDecimal currentValue = BigDecimal.ZERO;
        private BigDecimal currentWeight;
        private BigDecimal dAbs;
        private BigDecimal dRel;
        private boolean breached;

        private ClassDraft(AssetClass assetClass) { this.assetClass = assetClass; }

        private void calculate(BigDecimal nav, BigDecimal tauAbs, BigDecimal tauRel) {
            currentWeight = percent(currentValue, nav);
            dAbs = currentWeight.subtract(targetWeight.setScale(2, RoundingMode.HALF_UP));
            dRel = relative(dAbs, targetWeight);
            breached = RebalanceBands.breached(dAbs, dRel, currentValue, tauAbs, tauRel);
        }

        private RebalancingOutput.AssetClassItem toOutput(BigDecimal nav, boolean rebalance) {
            BigDecimal targetValue = nav.multiply(targetWeight).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            BigDecimal delta = rebalance ? targetValue.subtract(currentValue) : BigDecimal.ZERO.setScale(2);
            return RebalancingOutput.AssetClassItem.builder().assetClass(assetClass)
                    .targetWeight(targetWeight.setScale(2, RoundingMode.HALF_UP)).currentWeight(currentWeight)
                    .deltaAbsWeight(dAbs).deltaRelWeight(dRel).targetValue(targetValue).currentValue(currentValue)
                    .deltaValue(delta).action(delta.signum() > 0 ? "BUY" : delta.signum() < 0 ? "SELL" : "HOLD")
                    .breached(breached).build();
        }
    }
}
