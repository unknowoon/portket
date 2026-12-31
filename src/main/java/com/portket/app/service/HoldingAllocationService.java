package com.portket.app.service;

import com.portket.app.domain.ExchangeRate;
import com.portket.app.domain.Holding;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.dto.AllocationAxis;
import com.portket.app.dto.HoldingAllocationOutput;
import com.portket.app.dto.ValuationIssue;
import com.portket.app.finder.HoldingFinder;
import com.portket.app.repository.PortfolioRepository;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class HoldingAllocationService {

    private static final String UNCLASSIFIED = "UNCLASSIFIED";

    private final PortfolioRepository portfolioRepository;
    private final HoldingFinder holdingFinder;
    private final FxConversionService fxConversionService;

    @Transactional(readOnly = true)
    public HoldingAllocationOutput getAllocation(AllocationAxis axis) {
        User currentUser = SecurityUtils.getCurrentUserOrThrow();
        List<Portfolio> portfolios = portfolioRepository.findByUser(currentUser);

        List<Holding> allHoldings = new ArrayList<>();
        for (Portfolio portfolio : portfolios) {
            allHoldings.addAll(holdingFinder.getListByPortfolio(portfolio));
        }
        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMapForHoldings(allHoldings);

        Map<String, BigDecimal> bucketValues = new LinkedHashMap<>();
        List<ValuationIssue> missingData = new ArrayList<>();
        BigDecimal running = BigDecimal.ZERO;

        for (Holding holding : allHoldings) {
            if (holding.getQuantity().signum() == 0) continue;
            Instrument instrument = holding.getInstrument();
            BigDecimal price = instrument.getCurrentPrice();
            if (price == null || price.signum() <= 0) {
                missingData.add(new ValuationIssue(instrument.getId(), instrument.getTicker(), "NO_PRICE"));
                continue;
            }
            Optional<BigDecimal> converted = instrument.getCurrency() == null
                    ? Optional.empty()
                    : fxConversionService.toKrwOrEmpty(holding.getQuantity().multiply(price),
                            instrument.getCurrency(), fxMap);
            if (converted.isEmpty()) {
                missingData.add(new ValuationIssue(instrument.getId(), instrument.getTicker(), "NO_FX"));
                continue;
            }
            BigDecimal value = converted.get();

            String bucket = bucketOf(holding.getInstrument(), axis);
            bucketValues.merge(bucket, value, BigDecimal::add);
            running = running.add(value);
        }
        final BigDecimal total = running;
        boolean complete = missingData.isEmpty();

        List<HoldingAllocationOutput.AllocationItem> items = bucketValues.entrySet().stream()
                .map(entry -> HoldingAllocationOutput.AllocationItem.builder()
                        .bucket(entry.getKey())
                        .value(entry.getValue())
                        .weight(complete ? weightPercent(entry.getValue(), total) : null)
                        .build())
                .sorted(Comparator.comparing(HoldingAllocationOutput.AllocationItem::getValue).reversed())
                .toList();

        return HoldingAllocationOutput.builder()
                .axis(axis)
                .totalValue(complete ? total : null)
                .items(items)
                .valuationComplete(complete)
                .missingData(missingData.stream().distinct().toList())
                .build();
    }

    private static String bucketOf(Instrument instrument, AllocationAxis axis) {
        return switch (axis) {
            case ASSET_CLASS -> instrument.getAssetClass().name();
            case SECTOR      -> instrument.getSector() != null ? instrument.getSector().name() : UNCLASSIFIED;
            case REGION      -> instrument.getRegion() != null ? instrument.getRegion().name() : UNCLASSIFIED;
        };
    }

    private static BigDecimal weightPercent(BigDecimal value, BigDecimal total) {
        if (total.signum() == 0) return BigDecimal.ZERO;
        return value.multiply(BigDecimal.valueOf(100))
                .divide(total, 2, RoundingMode.HALF_UP);
    }
}
