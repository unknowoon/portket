package com.portket.config;

import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회귀 방지 — micrometer-tracing-bridge-brave 의 Tracer 빈이 실제로 컨텍스트에 로딩됨을 검증.
 *
 * build.gradle 의존성만으로는 "런타임에 Tracer 가 주입 가능한가" 를 보장하지 못한다.
 * Spring Boot autoconfig 가 깨지거나 conditional 이 막히면 sampling.probability 설정이
 * 의미를 잃고 traceId/spanId 가 MDC 에 주입되지 않는다.
 *
 * 본 테스트가 컨텍스트 부팅 + Tracer 빈 존재를 단언함으로써 의존성 제거·교체로 인한
 * 트레이싱 silent regression 을 차단한다.
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("분산 트레이싱 정책 회귀 방지")
class TracingPolicyTest {

    @Autowired
    private Tracer tracer;

    @Test
    @DisplayName("Tracer 빈이 컨텍스트에 등록되어 있어야 한다")
    void tracerBean_isPresent() {
        assertThat(tracer)
                .as("micrometer-tracing-bridge-brave 가 Tracer 빈을 등록해야 함. " +
                        "null 이면 sampling.probability 설정이 의미 없음")
                .isNotNull();
    }
}
