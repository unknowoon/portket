package com.portket.app.service;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.RiskLevel;
import com.portket.app.domain.Goal;
import com.portket.app.domain.InvestorProfile;
import com.portket.app.domain.User;
import com.portket.app.repository.GoalRepository;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.config.GoalRecommendationProperties;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class GoalService {

    // 합계 검증: 1.00 ± ALLOCATION_TOLERANCE 를 허용 (부동소수 오차 대응)
    private static final BigDecimal ALLOCATION_TOLERANCE = new BigDecimal("0.0001");
    private static final BigDecimal ALLOCATION_SUM = BigDecimal.ONE;

    private final GoalRepository goalRepository;
    private final InvestorProfileRepository investorProfileRepository;
    private final ObjectMapper objectMapper;
    private final GoalRecommendationProperties recommendationProperties;

    @Transactional
    public Goal upsert(Map<AssetClass, BigDecimal> targetAllocation, int horizonMonths) {
        Map<AssetClass, BigDecimal> validated = validateAllocation(targetAllocation);
        validateHorizon(horizonMonths);
        String json = toJson(validated);

        User user = SecurityUtils.getCurrentUserOrThrow();
        Goal goal = goalRepository.findByUserId(user.getId()).orElse(null);

        if (goal == null) {
            goal = Goal.builder()
                    .user(user)
                    .targetAllocation(json)
                    .horizonMonths(horizonMonths)
                    .build();
        } else {
            goal.setTargetAllocation(json);
            goal.setHorizonMonths(horizonMonths);
        }
        return goalRepository.save(goal);
    }

    @Transactional(readOnly = true)
    public Goal getCurrentGoal() {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        return goalRepository.findByUserId(userId)
                .orElseThrow(() -> new BizException(ErrorCode.GOAL_NOT_FOUND, null));
    }

    /**
     * 현재 사용자의 성향 진단 결과를 바탕으로 추천 Goal 을 반환한다.
     * 실제 저장은 하지 않으며, 호출자가 이 추천을 그대로 upsert 할 수 있다.
     */
    @Transactional(readOnly = true)
    public Recommendation recommend() {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        InvestorProfile profile = investorProfileRepository.findByUserId(userId)
                .orElseThrow(() -> new BizException(ErrorCode.INVESTOR_PROFILE_NOT_FOUND, null));

        return recommendFor(profile.getRiskLevel().toRiskScore());
    }

    /**
     * 성향 진단 없이 riskScore(1~5)로 추천 Goal 을 반환한다.
     *
     * <p>가입 직후 온보딩은 진단을 마치기 전에 사용자가 고른 톤으로 배분을 보여줘야
     * 한다. 진단 기반 {@link #recommend()} 와 같은 표를 참조하므로 두 경로의 추천이
     * 어긋나지 않는다.
     */
    @Transactional(readOnly = true)
    public Recommendation recommend(int riskScore) {
        try {
            RiskLevel.validateRiskScore(riskScore);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.INVALID_GOAL, ErrorCode.INVALID_GOAL.getCustomMessage());
        }
        return recommendFor(riskScore);
    }

    private Recommendation recommendFor(int riskScore) {
        Map<AssetClass, BigDecimal> allocation = recommendationProperties.allocation().get(riskScore);
        if (allocation == null) {
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR,
                    "riskScore " + riskScore + " 에 대한 추천 배분이 설정되지 않았습니다.");
        }
        return new Recommendation(
                RiskLevel.fromRiskScore(riskScore),
                riskScore,
                allocation,
                recommendationProperties.defaultHorizonMonths());
    }

    public Map<AssetClass, BigDecimal> parseAllocation(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<Map<AssetClass, BigDecimal>>() {});
        } catch (JsonProcessingException e) {
            log.error("목표 배분을 읽지 못했습니다.");
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    private Map<AssetClass, BigDecimal> validateAllocation(Map<AssetClass, BigDecimal> allocation) {
        if (allocation == null || allocation.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_GOAL, "목표 배분이 비어 있습니다.");
        }
        Map<AssetClass, BigDecimal> normalized = new EnumMap<>(AssetClass.class);
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<AssetClass, BigDecimal> entry : allocation.entrySet()) {
            AssetClass key = entry.getKey();
            BigDecimal value = entry.getValue();
            if (key == null) {
                throw new BizException(ErrorCode.INVALID_GOAL, "배분 키가 null 입니다.");
            }
            if (value == null || value.signum() < 0 || value.compareTo(BigDecimal.ONE) > 0) {
                throw new BizException(ErrorCode.INVALID_GOAL,
                        key + " 비중은 0~1 범위여야 합니다: " + value);
            }
            normalized.put(key, value);
            sum = sum.add(value);
        }
        if (sum.subtract(ALLOCATION_SUM).abs().compareTo(ALLOCATION_TOLERANCE) > 0) {
            throw new BizException(ErrorCode.INVALID_GOAL,
                    "배분 합계는 1.00 이어야 합니다 (현재 " + sum.setScale(4, RoundingMode.HALF_UP) + ").");
        }
        return normalized;
    }

    private void validateHorizon(int horizonMonths) {
        if (horizonMonths <= 0) {
            throw new BizException(ErrorCode.INVALID_GOAL,
                    "투자 기간은 1개월 이상이어야 합니다: " + horizonMonths);
        }
    }

    private String toJson(Map<AssetClass, BigDecimal> allocation) {
        try {
            return objectMapper.writeValueAsString(allocation);
        } catch (JsonProcessingException e) {
            log.error("목표 배분을 저장하지 못했습니다.");
            throw new BizException(ErrorCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    public record Recommendation(
            RiskLevel riskLevel,
            int riskScore,
            Map<AssetClass, BigDecimal> targetAllocation,
            int horizonMonths
    ) {}
}
