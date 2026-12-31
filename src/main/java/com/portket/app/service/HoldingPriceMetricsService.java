package com.portket.app.service;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.service.marketdata.MarketTradingDayResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

/**
 * 보유 종목의 단기/연초 대비 가격 변동률 계산.
 *
 * 정의:
 * - dailyChangePct = (currentPrice - prevClose) / prevClose * 100
 *   prevClose: price_history 에서 today 미만(<) 의 가장 최근 종가. 없으면 null 반환.
 * - ytdReturnPct = (currentPrice - ytdOpenClose) / ytdOpenClose * 100
 *   ytdOpenClose: 해당 연도 1/1 이후(포함) 가장 오래된 가격 포인트의 close. 없으면 null.
 *
 * null 의 의미: "데이터 부족". 0 과 구분되어야 함 (0 = 변동 없음).
 * 클라이언트는 null 을 받으면 "—" 표시 처리.
 *
 * Clock 주입으로 테스트에서 today 를 고정 가능.
 */
@Service
@RequiredArgsConstructor
public class HoldingPriceMetricsService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int PCT_SCALE = 4;

    private final PriceHistoryRepository priceHistoryRepository;
    private final Clock clock;
    private final MarketTradingDayResolver resolver;

    @Transactional(readOnly = true)
    public BigDecimal calcDailyChangePct(Instrument instrument) {
        BigDecimal current = instrument.getCurrentPrice();
        if (current == null || current.signum() <= 0) {
            return null;
        }
        LocalDate today = resolver.todayIn(instrument.getMarket(), clock);
        Optional<PriceHistory> prev = priceHistoryRepository
                .findFirstByInstrumentIdAndPriceDateLessThanOrderByPriceDateDesc(instrument.getId(), today);
        return prev.map(p -> pct(current, p.getClose())).orElse(null);
    }

    @Transactional(readOnly = true)
    public BigDecimal calcYtdReturnPct(Instrument instrument) {
        BigDecimal current = instrument.getCurrentPrice();
        if (current == null || current.signum() <= 0) {
            return null;
        }
        LocalDate yearStart = LocalDate.of(
                resolver.todayIn(instrument.getMarket(), clock).getYear(), 1, 1);
        Optional<PriceHistory> ytdOpen = priceHistoryRepository
                .findFirstByInstrumentIdAndPriceDateGreaterThanEqualOrderByPriceDateAsc(instrument.getId(), yearStart);
        return ytdOpen.map(p -> pct(current, p.getClose())).orElse(null);
    }

    private BigDecimal pct(BigDecimal current, BigDecimal base) {
        if (base == null || base.signum() == 0) return null;
        return current.subtract(base)
                .divide(base, PCT_SCALE + 2, RoundingMode.HALF_UP)
                .multiply(HUNDRED)
                .setScale(PCT_SCALE, RoundingMode.HALF_UP);
    }
}
