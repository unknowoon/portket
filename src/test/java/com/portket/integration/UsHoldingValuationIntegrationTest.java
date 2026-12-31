package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.Region;
import com.portket.app.domain.Holding;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.AllocationAxis;
import com.portket.app.dto.HoldingAllocationOutput;
import com.portket.app.repository.ExchangeRateRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.UserRepository;
import com.portket.app.service.HoldingAllocationService;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("미국 종목 보유 평가 통합 테스트")
class UsHoldingValuationIntegrationTest {

    @Autowired private HoldingAllocationService allocationService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private ExchangeRateRepository exchangeRateRepository;

    private User user;
    private Portfolio portfolio;
    private Instrument usStock;

    @BeforeEach
    void setUp() {
        exchangeRateRepository.deleteAll();

        user = userRepository.save(TestDataBuilder.createUser());
        portfolio = portfolioRepository.save(TestDataBuilder.createPortfolio(user));

        // NASDAQ AAPL — currentPrice=150 USD, currency=USD, region=US.
        String unique = UUID.randomUUID().toString().substring(0, 5).toUpperCase();
        usStock = instrumentRepository.save(Instrument.builder()
                .ticker("AAPL" + unique)
                .name("Apple Inc. " + unique)
                .currentPrice(new BigDecimal("150"))
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .assetClass(AssetClass.STOCK)
                .region(Region.US)
                .build());

        // 10 주 보유.
        holdingRepository.save(Holding.builder()
                .portfolio(portfolio)
                .instrument(usStock)
                .quantity(new BigDecimal("10"))
                .averagePrice(new BigDecimal("100"))
                .build());
    }

    @Test
    @DisplayName("USD→KRW 환율이 시드된 상태에서 미국 보유 평가 결과의 US region 평가금액이 0 이 아닌 KRW 값으로 등장한다")
    void usValuationWithFxRate() {
        // USDKRW close=1500. 평가금액 = 10 주 × 150 USD × 1500 = 2,250,000 KRW.
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, new BigDecimal("1500"));

        HoldingAllocationOutput out;
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            out = allocationService.getAllocation(AllocationAxis.REGION);
        }

        assertThat(out.getTotalValue()).isEqualByComparingTo("2250000.00");
        assertThat(out.getItems())
                .anySatisfy(item -> {
                    assertThat(item.getBucket()).isEqualTo("US");
                    assertThat(item.getValue()).isEqualByComparingTo("2250000.00");
                });
    }

    @Test
    @DisplayName("USD→KRW 환율이 없으면 평가액을 확정하지 않고 해당 보유의 환율 결측을 표시한다")
    void usValuationWithoutFxRate_isExplicitlyUnavailable() {
        HoldingAllocationOutput out;
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            out = allocationService.getAllocation(AllocationAxis.REGION);
        }

        assertThat(out.getTotalValue()).isNull();
        assertThat(out.isValuationComplete()).isFalse();
        assertThat(out.getMissingData()).singleElement().satisfies(issue -> {
            assertThat(issue.instrumentId()).isEqualTo(usStock.getId());
            assertThat(issue.ticker()).isEqualTo(usStock.getTicker());
            assertThat(issue.reason()).isEqualTo("NO_FX");
        });
        assertThat(out.getItems()).isEmpty();
    }

    @Test
    @DisplayName("같은 평가를 두 번 호출해도 결과가 같다 (멱등) — 수집 입력이 중복되어 들어와도 평가 입력은 중복되지 않는다")
    void valuationIsIdempotent() {
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, new BigDecimal("1500"));

        HoldingAllocationOutput first;
        HoldingAllocationOutput second;
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(user);
            first = allocationService.getAllocation(AllocationAxis.REGION);
            second = allocationService.getAllocation(AllocationAxis.REGION);
        }

        assertThat(first.getTotalValue()).isEqualByComparingTo(second.getTotalValue());
        assertThat(first.getItems()).hasSameSizeAs(second.getItems());
    }
}
