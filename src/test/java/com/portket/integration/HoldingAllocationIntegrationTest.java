package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Region;
import com.portket.app.constant.Sector;
import com.portket.app.domain.*;
import com.portket.app.dto.AllocationAxis;
import com.portket.app.dto.HoldingAllocationOutput;
import com.portket.app.repository.*;
import com.portket.app.domain.ExchangeRate;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("보유 자산 배분 집계 통합 테스트")
class HoldingAllocationIntegrationTest {

    @Autowired private HoldingAllocationService holdingAllocationService;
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
        // USD → KRW 환산 파이프라인 통과. 기존 기대값 유지를 위해 rate=1.0.
        TestDataBuilder.seedUsdKrwRate(exchangeRateRepository, java.math.BigDecimal.ONE);
    }

    @Test
    @DisplayName("ASSET_CLASS 축 - 보유 자산군별 평가액/비중 집계")
    void allocationByAssetClass() {
        Instrument stock1 = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK, Sector.TECHNOLOGY, Region.US);
        Instrument stock2 = saveInstrument("KRX", new BigDecimal("80"), AssetClass.STOCK, Sector.TECHNOLOGY, Region.KR);
        Instrument bond   = saveInstrument("KTB10", new BigDecimal("50"), AssetClass.BOND, null, Region.KR);
        Instrument etf    = saveInstrument("SPY", new BigDecimal("400"), AssetClass.ETF, null, Region.US);

        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock1, qty(10), price(90)));   // 1000
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, stock2, qty(5), price(70)));    // 400
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, bond,   qty(2), price(45)));    // 100
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, etf,    qty(1), price(380)));   // 400

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            HoldingAllocationOutput out = holdingAllocationService.getAllocation(AllocationAxis.ASSET_CLASS);

            assertThat(out.getAxis()).isEqualTo(AllocationAxis.ASSET_CLASS);
            assertThat(out.getTotalValue()).isEqualByComparingTo("1900");
            assertThat(out.getItems()).hasSize(3);
            // 정렬: STOCK 1400 > ETF 400 > BOND 100
            assertThat(out.getItems().get(0).getBucket()).isEqualTo("STOCK");
            assertThat(out.getItems().get(0).getValue()).isEqualByComparingTo("1400");
            assertThat(out.getItems().get(0).getWeight()).isEqualByComparingTo("73.68");
            assertThat(out.getItems().get(1).getBucket()).isEqualTo("ETF");
            assertThat(out.getItems().get(2).getBucket()).isEqualTo("BOND");
        }
    }

    @Test
    @DisplayName("SECTOR 축 - sector NULL 종목은 UNCLASSIFIED 버킷으로 집계")
    void allocationBySectorBucketsNullAsUnclassified() {
        Instrument tech = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK, Sector.TECHNOLOGY, Region.US);
        Instrument etf  = saveInstrument("SPY", new BigDecimal("400"), AssetClass.ETF, null, Region.US);

        holdingRepository.save(TestDataBuilder.createHolding(portfolio, tech, qty(10), price(90)));   // 1000
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, etf,  qty(1), price(380)));   // 400

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            HoldingAllocationOutput out = holdingAllocationService.getAllocation(AllocationAxis.SECTOR);

            assertThat(out.getTotalValue()).isEqualByComparingTo("1400");
            assertThat(out.getItems()).extracting(HoldingAllocationOutput.AllocationItem::getBucket)
                    .containsExactly("TECHNOLOGY", "UNCLASSIFIED");
        }
    }

    @Test
    @DisplayName("REGION 축 - 지역별 집계")
    void allocationByRegion() {
        Instrument us = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK, Sector.TECHNOLOGY, Region.US);
        Instrument kr = saveInstrument("KRX", new BigDecimal("80"), AssetClass.STOCK, Sector.TECHNOLOGY, Region.KR);

        holdingRepository.save(TestDataBuilder.createHolding(portfolio, us, qty(10), price(90))); // 1000
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, kr, qty(5), price(70)));  // 400

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            HoldingAllocationOutput out = holdingAllocationService.getAllocation(AllocationAxis.REGION);

            assertThat(out.getItems()).extracting(HoldingAllocationOutput.AllocationItem::getBucket)
                    .containsExactly("US", "KR");
            assertThat(out.getItems().get(0).getWeight()).isEqualByComparingTo("71.43");
            assertThat(out.getItems().get(1).getWeight()).isEqualByComparingTo("28.57");
        }
    }

    @Test
    @DisplayName("보유 없음 - total=0, items 빈 리스트")
    void allocationEmpty() {
        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            HoldingAllocationOutput out = holdingAllocationService.getAllocation(AllocationAxis.ASSET_CLASS);

            assertThat(out.getTotalValue()).isEqualByComparingTo("0");
            assertThat(out.getItems()).isEmpty();
        }
    }

    @Test
    @DisplayName("currentPrice NULL - 총액·비중을 확정하지 않고 결측을 표시")
    void allocationSkipsNullPrice() {
        Instrument priced  = saveInstrument("AAPL", new BigDecimal("100"), AssetClass.STOCK, Sector.TECHNOLOGY, Region.US);
        Instrument unpriced = saveInstrument("XXX", null, AssetClass.STOCK, Sector.TECHNOLOGY, Region.KR);

        holdingRepository.save(TestDataBuilder.createHolding(portfolio, priced,   qty(10), price(90))); // 1000
        holdingRepository.save(TestDataBuilder.createHolding(portfolio, unpriced, qty(5),  price(70))); // 제외

        try (MockedStatic<SecurityUtils> m = mockStatic(SecurityUtils.class)) {
            m.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            HoldingAllocationOutput out = holdingAllocationService.getAllocation(AllocationAxis.ASSET_CLASS);

            assertThat(out.getTotalValue()).isNull();
            assertThat(out.isValuationComplete()).isFalse();
            assertThat(out.getMissingData()).hasSize(1);
            assertThat(out.getMissingData().get(0).ticker()).isEqualTo(unpriced.getTicker());
            assertThat(out.getMissingData().get(0).reason()).isEqualTo("NO_PRICE");
            assertThat(out.getItems().get(0).getWeight()).isNull();
            assertThat(out.getItems()).hasSize(1);
        }
    }

    private Instrument saveInstrument(String ticker, BigDecimal price, AssetClass ac, Sector sector, Region region) {
        return instrumentRepository.save(TestDataBuilder.createInstrument(ticker, ticker, price, ac, sector, region));
    }

    private static BigDecimal qty(int v) { return BigDecimal.valueOf(v); }
    private static BigDecimal price(int v) { return BigDecimal.valueOf(v); }
}
