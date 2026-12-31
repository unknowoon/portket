package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.GoalRebalancingOutput;
import com.portket.app.repository.*;
import com.portket.app.service.GoalRebalancingService;
import com.portket.app.service.GoalService;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.TestDataBuilder;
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
import java.util.EnumMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("Goal 기반 리밸런싱 통합 테스트 (자산군 편차 분석)")
class GoalRebalancingIntegrationTest {

    @Autowired private GoalService goalService;
    @Autowired private GoalRebalancingService goalRebalancingService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;

    private User testUser;
    private Portfolio portfolio;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        portfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(testUser));
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, java.math.BigDecimal.ONE);
    }

    @Test
    @DisplayName("Goal 미설정 - GOAL_NOT_FOUND")
    void withoutGoal() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            assertThatThrownBy(() -> goalRebalancingService.analyze())
                    .isInstanceOf(BizException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.GOAL_NOT_FOUND);
        }
    }

    @Test
    @DisplayName("목표 60/35/5, 현재 STOCK 100% — STOCK DECREASE, BOND/CASH INCREASE")
    void deltaAcrossAssetClasses() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock, bd(10), bd(90))); // 1000

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            goalService.upsert(allocation("0.60", "0.35", "0.05"), 60);

            GoalRebalancingOutput out = goalRebalancingService.analyze();

            assertThat(out.getTotalValue()).isEqualByComparingTo("1000");
            assertThat(out.getHorizonMonths()).isEqualTo(60);

            Map<AssetClass, GoalRebalancingOutput.Item> by = byAssetClass(out);
            // STOCK: target 60 - current 100 = -40 → DECREASE
            assertThat(by.get(AssetClass.STOCK).getAction()).isEqualTo(GoalRebalancingOutput.Action.DECREASE);
            assertThat(by.get(AssetClass.STOCK).getDeltaWeight()).isEqualByComparingTo("-40.00");
            assertThat(by.get(AssetClass.STOCK).getDeltaValue()).isEqualByComparingTo("-400.00");
            // BOND: target 35 - current 0 = +35 → INCREASE
            assertThat(by.get(AssetClass.BOND).getAction()).isEqualTo(GoalRebalancingOutput.Action.INCREASE);
            assertThat(by.get(AssetClass.BOND).getTargetValue()).isEqualByComparingTo("350.00");
            // CASH: target 5 - current 0 = +5 → INCREASE
            assertThat(by.get(AssetClass.CASH).getAction()).isEqualTo(GoalRebalancingOutput.Action.INCREASE);

            // 정렬: |deltaWeight| 큰 순 → STOCK(40) > BOND(35) > CASH(5)
            assertThat(out.getItems()).extracting(i -> i.getAssetClass())
                    .containsExactly(AssetClass.STOCK, AssetClass.BOND, AssetClass.CASH);
        }
    }

    @Test
    @DisplayName("편차 0.5% 포인트 미만 — HOLD")
    void belowThresholdIsHold() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        Instrument bond  = saveInstrument("KTB", new BigDecimal("100"), AssetClass.BOND);
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock, bd(6), bd(100))); // 600
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, bond,  bd(4), bd(100))); // 400

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            // 목표 60/40 — 현재와 정확히 일치
            Map<AssetClass, BigDecimal> target = new EnumMap<>(AssetClass.class);
            target.put(AssetClass.STOCK, new BigDecimal("0.60"));
            target.put(AssetClass.BOND,  new BigDecimal("0.40"));
            goalService.upsert(target, 36);

            GoalRebalancingOutput out = goalRebalancingService.analyze();

            Map<AssetClass, GoalRebalancingOutput.Item> by = byAssetClass(out);
            assertThat(by.get(AssetClass.STOCK).getAction()).isEqualTo(GoalRebalancingOutput.Action.HOLD);
            assertThat(by.get(AssetClass.BOND).getAction()).isEqualTo(GoalRebalancingOutput.Action.HOLD);
        }
    }

    @Test
    @DisplayName("Goal 에 없는 자산군이지만 현재 보유 중 — DECREASE 로 권고")
    void ownedButNotInGoal() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        Instrument reit  = saveInstrument("VNQ", new BigDecimal("50"), AssetClass.REIT);
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock, bd(8), bd(90)));  // 800
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, reit,  bd(4), bd(50)));  // 200

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            Map<AssetClass, BigDecimal> target = new EnumMap<>(AssetClass.class);
            target.put(AssetClass.STOCK, new BigDecimal("1.00"));
            goalService.upsert(target, 24);

            GoalRebalancingOutput out = goalRebalancingService.analyze();

            Map<AssetClass, GoalRebalancingOutput.Item> by = byAssetClass(out);
            // REIT: target 0 - current 20 = -20 → DECREASE
            assertThat(by.get(AssetClass.REIT).getAction()).isEqualTo(GoalRebalancingOutput.Action.DECREASE);
            assertThat(by.get(AssetClass.REIT).getTargetWeight()).isEqualByComparingTo("0.00");
            assertThat(by.get(AssetClass.REIT).getCurrentWeight()).isEqualByComparingTo("20.00");
        }
    }

    @Test
    @DisplayName("빈 계좌(보유 없음) — breach 없이 모든 자산군 HOLD, overallAction 도 HOLD")
    void emptyAccount_AllHold() {
        // 보유를 전혀 시드하지 않음 — 계좌 총액 0.
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            goalService.upsert(allocation("0.60", "0.35", "0.05"), 60);

            GoalRebalancingOutput out = goalRebalancingService.analyze();

            assertThat(out.getTotalValue()).isEqualByComparingTo("0");
            assertThat(out.getOverallAction()).isEqualTo("HOLD");
            assertThat(out.getBreaches()).isEmpty();
            assertThat(out.getItems()).isNotEmpty();
            assertThat(out.getItems()).allSatisfy(item -> {
                assertThat(item.isBreached()).isFalse();
                assertThat(item.getAction()).isEqualTo(GoalRebalancingOutput.Action.HOLD);
            });
        }
    }

    private Instrument saveInstrument(String ticker, BigDecimal price, AssetClass ac) {
        return instrumentRepository.save(
                TestDataBuilder.createInstrument(ticker, ticker, price, ac, Sector.OTHER, Region.US));
    }

    private static Map<AssetClass, BigDecimal> allocation(String stock, String bond, String cash) {
        Map<AssetClass, BigDecimal> m = new EnumMap<>(AssetClass.class);
        m.put(AssetClass.STOCK, new BigDecimal(stock));
        m.put(AssetClass.BOND,  new BigDecimal(bond));
        m.put(AssetClass.CASH,  new BigDecimal(cash));
        return m;
    }

    private static Map<AssetClass, GoalRebalancingOutput.Item> byAssetClass(GoalRebalancingOutput out) {
        Map<AssetClass, GoalRebalancingOutput.Item> map = new EnumMap<>(AssetClass.class);
        out.getItems().forEach(i -> map.put(i.getAssetClass(), i));
        return map;
    }

    private static BigDecimal bd(int v) { return BigDecimal.valueOf(v); }
}
