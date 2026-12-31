package com.portket.app.service;

import com.portket.app.repository.PriceHistoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PriceStatusServiceTest {
    private final PriceHistoryRepository repository = mock(PriceHistoryRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-02T01:00:00Z"), ZoneId.of("Asia/Seoul"));
    private final PriceStatusService service = new PriceStatusService(repository, clock);

    @Test
    @DisplayName("과거 종가만 있으면 요청 시각 대신 그 종가 날짜를 표시한다")
    void returnsStoredDateWithoutClaimingFeedHealthy() {
        LocalDate date = LocalDate.of(2026, 9, 24);
        when(repository.findLatestPriceDate(LocalDate.of(2026, 10, 2))).thenReturn(Optional.of(date));

        var result = service.getStatus();

        assertThat(result.status()).isEqualTo("data_available");
        assertThat(result.latestPriceDate()).isEqualTo(date);
        assertThat(result.timestamp()).isEqualTo(date.atStartOfDay(clock.getZone()).toInstant().toEpochMilli());
        assertThat(result.timestamp()).isNotEqualTo(clock.millis());
        assertThat(result.scope()).isEqualTo("CATALOG_HISTORY");
    }

    @Test
    @DisplayName("수집 이력이 없으면 정상이나 현재 시각을 만들지 않는다")
    void noDataIsExplicit() {
        when(repository.findLatestPriceDate(any())).thenReturn(Optional.empty());

        var result = service.getStatus();

        assertThat(result.status()).isEqualTo("no_data");
        assertThat(result.latestPriceDate()).isNull();
        assertThat(result.timestamp()).isZero();
    }
}
