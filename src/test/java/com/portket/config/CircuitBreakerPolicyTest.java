package com.portket.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회귀 방지.
 * application.yml#resilience4j.circuitbreaker.configs.default 의 핵심 정책이
 * 부주의한 yml 변경으로 약화되는 것을 차단한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("CircuitBreaker 정책 회귀 방지")
class CircuitBreakerPolicyTest {

    /** 정책 가드 대상 전체 — 신규 인스턴스 추가 시 여기에도 반드시 등록(가드 누락 방지). */
    private static final String[] INSTANCES =
            {"exchangeRate", "yahooFinance", "yahooFinanceBackfill", "upbit"};

    @Autowired
    private CircuitBreakerRegistry registry;

    @Test
    @DisplayName("4개 외부 API instance 모두 등록되어 있다 - exchangeRate/yahooFinance/yahooFinanceBackfill/upbit")
    void instances_allRegistered() {
        assertThat(registry.getAllCircuitBreakers())
                .extracting(cb -> cb.getName())
                .contains(INSTANCES);
    }

    @Test
    @DisplayName("4개 instance 모두 동일 정책 - 슬라이딩창 10 / 실패율 50% / 30s OPEN / half-open 3")
    void allInstances_sharedDefaultPolicy() {
        for (String name : INSTANCES) {
            CircuitBreakerConfig cfg = registry.circuitBreaker(name).getCircuitBreakerConfig();

            assertThat(cfg.getSlidingWindowSize())
                    .as("%s slidingWindowSize", name)
                    .isEqualTo(10);
            assertThat(cfg.getFailureRateThreshold())
                    .as("%s failureRateThreshold", name)
                    .isEqualTo(50f);
            assertThat(cfg.getMaxWaitDurationInHalfOpenState().toSeconds())
                    .as("%s waitDurationInOpenState", name)
                    .isLessThanOrEqualTo(30);
            assertThat(cfg.getPermittedNumberOfCallsInHalfOpenState())
                    .as("%s permittedNumberOfCallsInHalfOpenState", name)
                    .isEqualTo(3);
        }
    }

    @Test
    @DisplayName("OPEN 대기시간 30초 - 너무 짧으면 장애 API 폭주, 너무 길면 복구 지연")
    void waitDurationInOpenState_is30Seconds() {
        for (String name : INSTANCES) {
            CircuitBreakerConfig cfg = registry.circuitBreaker(name).getCircuitBreakerConfig();
            assertThat(cfg.getWaitIntervalFunctionInOpenState().apply(1))
                    .as("%s wait interval", name)
                    .isEqualTo(Duration.ofSeconds(30).toMillis());
        }
    }

    @Test
    @DisplayName("IllegalArgumentException 은 실패로 카운트되지 않는다 - 클라이언트 잘못은 회로 열지 않음")
    void illegalArgumentException_isIgnored() {
        for (String name : INSTANCES) {
            CircuitBreakerConfig cfg = registry.circuitBreaker(name).getCircuitBreakerConfig();
            assertThat(cfg.getIgnoreExceptionPredicate().test(new IllegalArgumentException("bad symbol")))
                    .as("%s should ignore IllegalArgumentException", name)
                    .isTrue();
            // 일반 RuntimeException 은 정상적으로 실패로 카운트되어야 함
            assertThat(cfg.getIgnoreExceptionPredicate().test(new RuntimeException("network down")))
                    .as("%s should NOT ignore generic RuntimeException", name)
                    .isFalse();
        }
    }
}
