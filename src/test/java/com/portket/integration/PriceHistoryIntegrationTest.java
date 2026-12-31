package com.portket.integration;

import com.portket.app.domain.Instrument;
import com.portket.app.domain.PriceHistory;
import com.portket.app.dto.PriceHistoryOutput;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PriceHistoryRepository;
import com.portket.app.service.PriceHistoryService;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("가격 이력 통합 테스트")
class PriceHistoryIntegrationTest {

    @Autowired private PriceHistoryService priceHistoryService;
    @Autowired private PriceHistoryRepository priceHistoryRepository;
    @Autowired private InstrumentRepository instrumentRepository;

    private Instrument apple;

    @BeforeEach
    void setUp() {
        apple = instrumentRepository.save(TestDataBuilder.createInstrument(
                "AAPL", "Apple", new BigDecimal("150")));
    }

    @Test
    @DisplayName("기간 조회 - 오름차순 포인트 + 시작/종료 종가 + 수익률")
    void rangeWithReturn() {
        save(apple, LocalDate.of(2025, 1, 1), "100.00");
        save(apple, LocalDate.of(2025, 1, 5), "105.00");
        save(apple, LocalDate.of(2025, 1, 10), "120.00");

        PriceHistoryOutput out = priceHistoryService.getHistory(
                apple.getTicker(), LocalDate.of(2025, 1, 1), LocalDate.of(2025, 1, 10));

        assertThat(out.getTicker()).isEqualTo(apple.getTicker());
        assertThat(out.getPoints()).hasSize(3);
        assertThat(out.getPoints().get(0).getDate()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(out.getStartClose()).isEqualByComparingTo("100.00");
        assertThat(out.getEndClose()).isEqualByComparingTo("120.00");
        assertThat(out.getReturnPct()).isEqualByComparingTo("20.00"); // (120-100)/100 * 100
    }

    @Test
    @DisplayName("기간 내 데이터 없음 - 빈 points, null 수익률")
    void emptyRange() {
        PriceHistoryOutput out = priceHistoryService.getHistory(
                apple.getTicker(), LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31));

        assertThat(out.getPoints()).isEmpty();
        assertThat(out.getStartClose()).isNull();
        assertThat(out.getEndClose()).isNull();
        assertThat(out.getReturnPct()).isNull();
    }

    @Test
    @DisplayName("from > to - INVALID_INPUT 예외")
    void reversedRange() {
        assertThatThrownBy(() -> priceHistoryService.getHistory(
                apple.getTicker(), LocalDate.of(2025, 1, 10), LocalDate.of(2025, 1, 1)))
                .isInstanceOf(BizException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT);
    }

    @Test
    @DisplayName("동일 instrument + 동일 date UNIQUE 제약 - updateClose 로 UPSERT")
    void upsertSameDate() {
        LocalDate today = LocalDate.of(2025, 3, 1);
        PriceHistory first = save(apple, today, "100.00");

        first.updateClose(new BigDecimal("110.00"));
        priceHistoryRepository.save(first);

        PriceHistoryOutput out = priceHistoryService.getHistory(apple.getTicker(), today, today);
        assertThat(out.getPoints()).hasSize(1);
        assertThat(out.getPoints().get(0).getClose()).isEqualByComparingTo("110.00");
    }

    private PriceHistory save(Instrument instrument, LocalDate date, String close) {
        return priceHistoryRepository.save(PriceHistory.builder()
                .instrument(instrument)
                .priceDate(date)
                .close(new BigDecimal(close))
                .build());
    }
}
