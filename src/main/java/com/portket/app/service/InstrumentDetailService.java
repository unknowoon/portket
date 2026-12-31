package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.*;
import com.portket.app.dto.InstrumentDetailOutput;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.repository.DividendRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class InstrumentDetailService {

    private final InstrumentFinder instrumentFinder;
    private final PortfolioRepository portfolioRepository;
    private final HoldingRepository holdingRepository;
    private final TransactionRepository transactionRepository;
    private final DividendRepository dividendRepository;
    private final PriceHistoryRepository priceHistoryRepository;
    private final FxConversionService fxConversionService;
    private final MarketTradingDayResolver tradingDayResolver;
    private final Clock clock;

    @Transactional(readOnly = true)
    public InstrumentDetailOutput getMyDetail(String ticker) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        Instrument instrument = instrumentFinder.validTicker(ticker);

        List<Portfolio> portfolios = portfolioRepository.findByUser(user);
        List<Holding> holdings = portfolios.isEmpty() ? List.of()
                : holdingRepository.findByPortfolioInAndInstrument(portfolios, instrument);

        Map<String, ExchangeRate> fxMap = fxConversionService.loadFxMap(
                EnumSet.of(instrument.getCurrency() != null ? instrument.getCurrency() : Currency.USD));

        List<Dividend> dividendEntities = dividendRepository
                .findByUserIdAndInstrumentIdOrderByPayDateDesc(user.getId(), instrument.getId());

        InstrumentDetailOutput.HoldingSummary holdingSummary = holdings.isEmpty()
                ? null
                : buildHoldingSummary(user, instrument, holdings, dividendEntities, fxMap);

        List<InstrumentDetailOutput.DividendItem> dividends = dividendEntities.stream()
                .map(InstrumentDetailService::toDividendItem)
                .toList();

        return InstrumentDetailOutput.builder()
                .ticker(instrument.getTicker())
                .name(instrument.getName())
                .country(instrument.getCountry())
                .market(instrument.getMarket())
                .currency(instrument.getCurrency() != null ? instrument.getCurrency().getCode() : null)
                .currentPrice(instrument.getCurrentPrice())
                .assetClass(instrument.getAssetClass())
                .sector(instrument.getSector())
                .region(instrument.getRegion())
                .myHolding(holdingSummary)
                .dividends(dividends)
                .periodReturns(buildPeriodReturns(instrument))
                .build();
    }

    private InstrumentDetailOutput.PeriodReturns buildPeriodReturns(Instrument instrument) {
        // 기간 수익률 앵커는 시장 인지 today — 일일 등락률(HoldingPriceMetricsService)과 같은
        // 좌표를 쓴다. KST 앵커를 유지하면 미국 종목에서 두 API 의 "오늘"이 하루 갈라진다.
        // daysHeld(보유일수)는 사용자 관점 달력일이므로 KST(clock) 유지.
        LocalDate today = tradingDayResolver.todayIn(instrument.getMarket(), clock);
        BigDecimal currentClose = latestClose(instrument, today);
        if (currentClose == null) {
            return InstrumentDetailOutput.PeriodReturns.builder().build();
        }
        return InstrumentDetailOutput.PeriodReturns.builder()
                .oneMonthPct(returnPct(instrument, today.minusDays(30), currentClose))
                .threeMonthPct(returnPct(instrument, today.minusDays(90), currentClose))
                .oneYearPct(returnPct(instrument, today.minusDays(365), currentClose))
                .build();
    }

    private BigDecimal latestClose(Instrument instrument, LocalDate notAfter) {
        return priceHistoryRepository
                .findTopByInstrumentIdOrderByPriceDateDesc(instrument.getId())
                .filter(p -> !p.getPriceDate().isAfter(notAfter))
                .map(PriceHistory::getClose)
                .orElse(instrument.getCurrentPrice());
    }

    /** 기준일 이후(포함) 가장 오래된 종가 대비 현재가의 변화율(%). 데이터 없으면 null. */
    private BigDecimal returnPct(Instrument instrument, LocalDate startFrom, BigDecimal currentClose) {
        return priceHistoryRepository
                .findFirstByInstrumentIdAndPriceDateGreaterThanEqualOrderByPriceDateAsc(
                        instrument.getId(), startFrom)
                .map(PriceHistory::getClose)
                .filter(start -> start.signum() > 0)
                .map(start -> currentClose.subtract(start)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(start, 2, RoundingMode.HALF_UP))
                .orElse(null);
    }

    private InstrumentDetailOutput.HoldingSummary buildHoldingSummary(
            User user, Instrument instrument, List<Holding> holdings,
            List<Dividend> dividendEntities, Map<String, ExchangeRate> fxMap) {
        Currency nativeCurrency = instrument.getCurrency() != null ? instrument.getCurrency() : Currency.USD;
        BigDecimal totalQuantity = BigDecimal.ZERO;
        BigDecimal weightedCostNative = BigDecimal.ZERO;
        for (Holding h : holdings) {
            totalQuantity = totalQuantity.add(h.getQuantity());
            weightedCostNative = weightedCostNative.add(h.getQuantity().multiply(h.getAveragePrice()));
        }

        BigDecimal averagePriceNative = totalQuantity.signum() == 0
                ? BigDecimal.ZERO
                : weightedCostNative.divide(totalQuantity, 4, RoundingMode.HALF_UP);

        BigDecimal currentPriceNative = instrument.getCurrentPrice() != null
                ? instrument.getCurrentPrice() : BigDecimal.ZERO;
        BigDecimal currentValueNative = totalQuantity.multiply(currentPriceNative);

        BigDecimal totalCostKrw    = fxConversionService.toKrw(weightedCostNative, nativeCurrency, fxMap);
        BigDecimal currentValueKrw = fxConversionService.toKrw(currentValueNative, nativeCurrency, fxMap);
        BigDecimal unrealizedGainKrw = currentValueKrw.subtract(totalCostKrw);
        BigDecimal unrealizedGainPct = totalCostKrw.signum() == 0
                ? null
                : unrealizedGainKrw.multiply(BigDecimal.valueOf(100))
                    .divide(totalCostKrw, 2, RoundingMode.HALF_UP);

        LocalDate firstBuyDate = firstBuyDate(user, instrument);
        Integer daysHeld = null;
        BigDecimal annualizedReturnPct = null;
        if (firstBuyDate != null) {
            long days = ChronoUnit.DAYS.between(firstBuyDate, LocalDate.now(clock));
            daysHeld = (int) days;
            if (days > 0 && unrealizedGainPct != null) {
                annualizedReturnPct = unrealizedGainPct
                        .multiply(BigDecimal.valueOf(365))
                        .divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
            }
        }

        BigDecimal totalDividendKrw = BigDecimal.ZERO;
        for (Dividend d : dividendEntities) {
            totalDividendKrw = totalDividendKrw.add(
                    fxConversionService.toKrw(d.getTotalAmount(), d.getCurrency(), fxMap));
        }

        return InstrumentDetailOutput.HoldingSummary.builder()
                .totalQuantity(totalQuantity)
                .averagePrice(averagePriceNative) // native 단가는 그대로 (해석이 단순)
                .totalCost(totalCostKrw)
                .currentValue(currentValueKrw)
                .unrealizedGain(unrealizedGainKrw)
                .unrealizedGainPct(unrealizedGainPct)
                .firstBuyDate(firstBuyDate)
                .daysHeld(daysHeld)
                .annualizedReturnPct(annualizedReturnPct)
                .totalDividendAmount(totalDividendKrw)
                .build();
    }

    private LocalDate firstBuyDate(User user, Instrument instrument) {
        List<Transaction> txs = transactionRepository
                .findByUserAndInstrumentOrderByTransactionDateAscIdAsc(user, instrument);
        for (Transaction tx : txs) {
            if (tx.getTransactionType() == TransactionType.BUY) {
                return tx.getTransactionDate();
            }
        }
        return null;
    }

    private static InstrumentDetailOutput.DividendItem toDividendItem(Dividend d) {
        return InstrumentDetailOutput.DividendItem.builder()
                .payDate(d.getPayDate())
                .amountPerShare(d.getAmountPerShare())
                .shares(d.getShares())
                .totalAmount(d.getTotalAmount())
                .currency(d.getCurrency() != null ? d.getCurrency().getCode() : null)
                .source(d.getSource())
                .memo(d.getMemo())
                .build();
    }
}
