package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.NotificationType;
import com.portket.app.domain.Goal;
import com.portket.app.domain.User;
import com.portket.app.dto.AllocationAxis;
import com.portket.app.dto.GoalRebalancingOutput;
import com.portket.app.dto.HoldingAllocationOutput;
import com.portket.app.service.support.RebalanceBands;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Goal(자산군 목표 배분) 단위 리밸런싱 분석 — 이중 밴드 임계값(Dual-Band Threshold) 알고리즘.
 *
 * <p>τ_abs / τ_rel 은 기본값({@link RebalanceBands}) 을 사용한다. Goal 은
 * 사용자 단위인 반면 {@code RebalancePolicy} 는 portfolio 단위라 직접 매핑하지 않는다.</p>
 *
 * <p>보유 총액이 0(빈 계좌)이면 리밸런싱 판정이 무의미하므로 breach 없이 HOLD 로 반환한다
 * — 빈 계좌에 REBALANCE 판정·알림이 나가는 것을 막는다.</p>
 */
@Service
@RequiredArgsConstructor
public class GoalRebalancingService {

    private static final BigDecimal TAU_ABS = RebalanceBands.DEFAULT_TAU_ABS;  // %p
    private static final BigDecimal TAU_REL = RebalanceBands.DEFAULT_TAU_REL;  // %

    private final GoalService goalService;
    private final HoldingAllocationService holdingAllocationService;
    private final NotificationService notificationService;

    @Transactional(readOnly = true)
    public GoalRebalancingOutput analyze() {
        Goal goal = goalService.getCurrentGoal();
        Map<AssetClass, BigDecimal> targetRatio = goalService.parseAllocation(goal.getTargetAllocation());
        HoldingAllocationOutput holdings = holdingAllocationService.getAllocation(AllocationAxis.ASSET_CLASS);

        // 결측으로 줄어든 자산을 정상적인 0원/유지 판정으로 해석하지 않는다.
        if (!holdings.isValuationComplete()) {
            return GoalRebalancingOutput.builder()
                    .totalValue(null)
                    .horizonMonths(goal.getHorizonMonths())
                    .overallAction("DATA_UNAVAILABLE")
                    .valuationComplete(false)
                    .missingData(holdings.getMissingData())
                    .breaches(List.of())
                    .appliedTauAbs(TAU_ABS)
                    .appliedTauRel(TAU_REL)
                    .asOf(Instant.now())
                    .items(List.of())
                    .build();
        }

        Map<AssetClass, BigDecimal> currentValues = currentValuesByAssetClass(holdings);
        BigDecimal total = holdings.getTotalValue();

        Map<AssetClass, GoalRebalancingOutput.Item> items = new EnumMap<>(AssetClass.class);
        for (AssetClass ac : unionKeys(targetRatio, currentValues)) {
            BigDecimal targetPct = percent(targetRatio.getOrDefault(ac, BigDecimal.ZERO));       // 0~100
            BigDecimal currentValue = currentValues.getOrDefault(ac, BigDecimal.ZERO);
            BigDecimal currentPct = total.signum() == 0
                    ? BigDecimal.ZERO
                    : currentValue.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP);
            BigDecimal targetValue = total.multiply(targetRatio.getOrDefault(ac, BigDecimal.ZERO))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal deltaValue = targetValue.subtract(currentValue);
            BigDecimal dAbs = currentPct.subtract(targetPct);                                     // %p (= deltaWeight 의 부호 반전)
            BigDecimal dRel = targetPct.signum() > 0
                    ? currentPct.subtract(targetPct)
                            .multiply(BigDecimal.valueOf(100))
                            .divide(targetPct, 2, RoundingMode.HALF_UP)                          // %
                    : null;

            // 빈 계좌(총액 0)는 판정 무의미 — breach 없이 HOLD.
            boolean breached = total.signum() > 0
                    && RebalanceBands.breached(dAbs, dRel, currentValue, TAU_ABS, TAU_REL);

            // deltaWeight 호환 — 기존 의미는 targetPct − currentPct (양수면 매수 권고 방향).
            BigDecimal deltaWeight = targetPct.subtract(currentPct);

            items.put(ac, GoalRebalancingOutput.Item.builder()
                    .assetClass(ac)
                    .targetWeight(targetPct)
                    .currentWeight(currentPct)
                    .deltaWeight(deltaWeight)
                    .deltaRelWeight(dRel)
                    .targetValue(targetValue)
                    .currentValue(currentValue)
                    .deltaValue(deltaValue)
                    .breached(breached)
                    .build());
        }

        // 전체 트리거 결정
        boolean rebalance = items.values().stream().anyMatch(GoalRebalancingOutput.Item::isBreached);
        List<String> breaches = rebalance
                ? items.values().stream().filter(GoalRebalancingOutput.Item::isBreached)
                        .map(i -> i.getAssetClass().name()).toList()
                : List.of();

        // action 확정 — HOLD 면 모두 HOLD, REBALANCE 면 breach 항목만 INCREASE/DECREASE
        for (GoalRebalancingOutput.Item i : items.values()) {
            if (!rebalance || !i.isBreached()) {
                i.setAction(GoalRebalancingOutput.Action.HOLD);
            } else {
                // deltaWeight > 0 (target > current) 이면 매수 필요 → INCREASE
                i.setAction(i.getDeltaWeight().signum() > 0
                        ? GoalRebalancingOutput.Action.INCREASE
                        : GoalRebalancingOutput.Action.DECREASE);
            }
        }

        List<GoalRebalancingOutput.Item> sorted = new ArrayList<>(items.values());
        sorted.sort(Comparator.comparing((GoalRebalancingOutput.Item i) -> i.getDeltaWeight().abs()).reversed());

        return GoalRebalancingOutput.builder()
                .totalValue(total)
                .horizonMonths(goal.getHorizonMonths())
                .overallAction(rebalance ? "REBALANCE" : "HOLD")
                .breaches(breaches)
                .appliedTauAbs(TAU_ABS)
                .appliedTauRel(TAU_REL)
                .asOf(Instant.now())
                .items(sorted)
                .build();
    }

    /**
     * 분석 후 이중 밴드 트리거가 통과(REBALANCE)면 리밸런싱 시그널 알림을 발행한다.
     * HOLD 면 알림 없이 분석 결과만 반환.
     */
    @Transactional
    public GoalRebalancingOutput analyzeAndNotify() {
        GoalRebalancingOutput out = analyze();

        if (!"REBALANCE".equals(out.getOverallAction())) {
            return out;
        }

        List<GoalRebalancingOutput.Item> significant = out.getItems().stream()
                .filter(GoalRebalancingOutput.Item::isBreached)
                .toList();

        User user = SecurityUtils.getCurrentUserOrThrow();
        String title = "리밸런싱 권고: " + significant.size() + "개 자산군 편차 감지";
        StringBuilder msg = new StringBuilder();
        for (GoalRebalancingOutput.Item i : significant) {
            if (msg.length() > 0) msg.append(", ");
            msg.append(i.getAssetClass()).append(" ")
               .append(i.getDeltaWeight().signum() < 0 ? "+" : "")
               .append(i.getDeltaWeight().negate()).append("%p");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tauAbs", TAU_ABS);
        payload.put("tauRel", TAU_REL);
        payload.put("items", significant);
        notificationService.publish(user, NotificationType.REBALANCING_SIGNAL,
                title, msg.toString(), payload);
        return out;
    }

    private static Map<AssetClass, BigDecimal> currentValuesByAssetClass(HoldingAllocationOutput holdings) {
        Map<AssetClass, BigDecimal> result = new HashMap<>();
        for (HoldingAllocationOutput.AllocationItem item : holdings.getItems()) {
            // ASSET_CLASS 축은 NOT NULL 이므로 UNCLASSIFIED 는 발생하지 않는다.
            result.put(AssetClass.valueOf(item.getBucket()), item.getValue());
        }
        return result;
    }

    private static Iterable<AssetClass> unionKeys(
            Map<AssetClass, BigDecimal> a, Map<AssetClass, BigDecimal> b) {
        EnumMap<AssetClass, Boolean> set = new EnumMap<>(AssetClass.class);
        a.keySet().forEach(k -> set.put(k, true));
        b.keySet().forEach(k -> set.put(k, true));
        return set.keySet();
    }

    private static BigDecimal percent(BigDecimal ratio) {
        return ratio.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }
}
