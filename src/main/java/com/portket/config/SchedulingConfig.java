package com.portket.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 시각 기반 트리거 활성화. 끌 수 있도록 메인 클래스에서 분리했다.
 *
 * <p>배치 전용 실행 모드에서는 꺼야 한다. 두 가지 이유가 있다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
