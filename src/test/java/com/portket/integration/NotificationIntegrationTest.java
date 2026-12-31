package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.NotificationType;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Notification;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.repository.*;
import com.portket.app.service.GoalRebalancingService;
import com.portket.app.service.GoalService;
import com.portket.app.service.NotificationService;
import com.portket.exception.BizException;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("Notification 통합 테스트")
class NotificationIntegrationTest {

    @Autowired private NotificationService notificationService;
    @Autowired private NotificationRepository notificationRepository;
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
    @DisplayName("publish + list - 최신순 반환, 미읽음 필터 동작")
    void publishAndList() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            notificationService.publish(testUser, NotificationType.SYSTEM, "공지 1", "본문 1", null);
            notificationService.publish(testUser, NotificationType.SYSTEM, "공지 2", "본문 2", Map.of("k", "v"));

            List<Notification> all = notificationService.listForCurrentUser(false);
            assertThat(all).hasSize(2);

            assertThat(notificationService.unreadCountForCurrentUser()).isEqualTo(2);

            Long firstId = all.get(0).getId();
            notificationService.markRead(firstId);

            assertThat(notificationService.listForCurrentUser(true)).hasSize(1);
            assertThat(notificationService.unreadCountForCurrentUser()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("markRead - 다른 사용자 알림이면 NOT_FOUND")
    void markReadForeignFails() {
        User other = userRepository.save(TestDataBuilder.createUser());
        Notification foreign = notificationRepository.save(Notification.builder()
                .user(other).type(NotificationType.SYSTEM)
                .title("foreign").message("x").build());

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            assertThatThrownBy(() -> notificationService.markRead(foreign.getId()))
                    .isInstanceOf(BizException.class);
        }
    }

    @Test
    @DisplayName("analyzeAndNotify - 편차 5%p 이상이면 REBALANCING_SIGNAL 알림 발행")
    void rebalancingSignalPublished() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        // 전량 STOCK → 목표 60/40 기준 STOCK 40%p 초과
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock, BigDecimal.valueOf(10), BigDecimal.valueOf(90)));

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            Map<AssetClass, BigDecimal> target = new EnumMap<>(AssetClass.class);
            target.put(AssetClass.STOCK, new BigDecimal("0.60"));
            target.put(AssetClass.BOND,  new BigDecimal("0.40"));
            goalService.upsert(target, 60);

            goalRebalancingService.analyzeAndNotify();

            List<Notification> created = notificationService.listForCurrentUser(false);
            assertThat(created).hasSize(1);
            assertThat(created.get(0).getType()).isEqualTo(NotificationType.REBALANCING_SIGNAL);
            assertThat(created.get(0).getTitle()).contains("리밸런싱 권고");
            assertThat(created.get(0).getPayload()).contains("STOCK");
        }
    }

    @Test
    @DisplayName("analyzeAndNotify - 편차 5%p 미만이면 알림 미발행")
    void noSignalWhenDeltaSmall() {
        Instrument stock = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK);
        Instrument bond  = saveInstrument("KTB", new BigDecimal("100"), AssetClass.BOND);
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock, BigDecimal.valueOf(6), BigDecimal.valueOf(100))); // 600
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, bond,  BigDecimal.valueOf(4), BigDecimal.valueOf(100))); // 400

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            Map<AssetClass, BigDecimal> target = new EnumMap<>(AssetClass.class);
            target.put(AssetClass.STOCK, new BigDecimal("0.60"));
            target.put(AssetClass.BOND,  new BigDecimal("0.40"));
            goalService.upsert(target, 60);

            goalRebalancingService.analyzeAndNotify();

            assertThat(notificationService.listForCurrentUser(false)).isEmpty();
        }
    }

    @Test
    @DisplayName("analyzeAndNotify - 빈 계좌(보유 없음)이면 REBALANCING_SIGNAL 알림을 발행하지 않는다")
    void noSignalWhenAccountEmpty() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            Map<AssetClass, BigDecimal> target = new EnumMap<>(AssetClass.class);
            target.put(AssetClass.STOCK, new BigDecimal("0.60"));
            target.put(AssetClass.BOND,  new BigDecimal("0.40"));
            goalService.upsert(target, 60);

            goalRebalancingService.analyzeAndNotify();

            assertThat(notificationService.listForCurrentUser(false)).isEmpty();
        }
    }

    private Instrument saveInstrument(String ticker, BigDecimal price, AssetClass ac) {
        return instrumentRepository.save(
                TestDataBuilder.createInstrument(ticker, ticker, price, ac, Sector.OTHER, Region.US));
    }
}
