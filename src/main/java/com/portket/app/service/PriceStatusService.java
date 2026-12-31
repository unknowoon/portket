package com.portket.app.service;

import com.portket.app.dto.record.PriceStatusOutput;
import com.portket.app.repository.PriceHistoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;

/** 저장 이력의 기준일을 제공한다. 전체 피드의 정상 여부를 추정하지 않는다. */
@Service
@RequiredArgsConstructor
public class PriceStatusService {
    private final PriceHistoryRepository priceHistoryRepository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public PriceStatusOutput getStatus() {
        LocalDate latest = priceHistoryRepository.findLatestPriceDate(LocalDate.now(clock)).orElse(null);
        return new PriceStatusOutput("Price History", latest == null ? "no_data" : "data_available",
                latest == null ? 0L : latest.atStartOfDay(clock.getZone()).toInstant().toEpochMilli(),
                new PriceStatusOutput.Endpoints("/api/prices/{symbol}", "/api/prices/batch",
                        "/api/prices/update/all", "/api/prices/update"), latest, "CATALOG_HISTORY");
    }
}
