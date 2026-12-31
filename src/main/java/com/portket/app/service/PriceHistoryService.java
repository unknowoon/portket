package com.portket.app.service;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.dto.PriceHistoryOutput;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PriceHistoryService {

    private final InstrumentFinder instrumentFinder;
    private final PriceHistoryRepository priceHistoryRepository;

    @Transactional(readOnly = true)
    public PriceHistoryOutput getHistory(String ticker, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new BizException(ErrorCode.INVALID_INPUT, "기간(from/to)이 유효하지 않습니다.");
        }
        Instrument instrument = instrumentFinder.validTicker(ticker);

        List<PriceHistory> rows = priceHistoryRepository
                .findByInstrumentIdAndPriceDateBetweenOrderByPriceDateAsc(
                        instrument.getId(), from, to);

        List<PriceHistoryOutput.Point> points = rows.stream()
                .map(r -> PriceHistoryOutput.Point.builder()
                        .date(r.getPriceDate())
                        .close(r.getClose())
                        .build())
                .toList();

        BigDecimal startClose = points.isEmpty() ? null : points.get(0).getClose();
        BigDecimal endClose   = points.isEmpty() ? null : points.get(points.size() - 1).getClose();
        BigDecimal returnPct  = (startClose != null && endClose != null && startClose.signum() > 0)
                ? endClose.subtract(startClose).multiply(BigDecimal.valueOf(100))
                        .divide(startClose, 2, RoundingMode.HALF_UP)
                : null;

        return PriceHistoryOutput.builder()
                .ticker(instrument.getTicker())
                .from(from)
                .to(to)
                .points(points)
                .startClose(startClose)
                .endClose(endClose)
                .returnPct(returnPct)
                .build();
    }
}
