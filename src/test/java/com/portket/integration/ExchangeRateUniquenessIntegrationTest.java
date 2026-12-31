package com.portket.integration;

import com.portket.app.domain.ExchangeRate;
import com.portket.app.repository.ExchangeRateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("환율 유니크 제약 통합 테스트")
class ExchangeRateUniquenessIntegrationTest {

    @Autowired
    private ExchangeRateRepository exchangeRateRepository;

    @Test
    @DisplayName("같은 (currency_pair, rate_date) 두 번 저장 시 두 번째가 DataIntegrityViolationException")
    void duplicatePairDate_throwsDataIntegrityViolation() {
        String pair = "ZZZTST_D07";
        LocalDate date = LocalDate.of(2099, 1, 1);

        ExchangeRate first = ExchangeRate.builder()
                .currencyPair(pair)
                .rateDate(date)
                .close(new BigDecimal("1300.0000"))
                .build();
        exchangeRateRepository.saveAndFlush(first);

        ExchangeRate duplicate = ExchangeRate.builder()
                .currencyPair(pair)
                .rateDate(date)
                .close(new BigDecimal("1400.0000"))
                .build();

        try {
            assertThatThrownBy(() -> exchangeRateRepository.saveAndFlush(duplicate))
                    .as("uq_exchange_rate_pair_date UNIQUE 제약이 누락됨")
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            // 다음 테스트 격리 — 본 픽스처 정리 (트랜잭션 롤백을 쓰지 않는 이유:
            //   DataIntegrityViolationException 이후 트랜잭션이 rollback-only 상태가 되어
            //   @Transactional 자동 롤백 시점까지 다른 작업 불가)
            exchangeRateRepository.findByCurrencyPairAndRateDate(pair, date)
                    .ifPresent(exchangeRateRepository::delete);
            exchangeRateRepository.flush();
        }
    }
}
