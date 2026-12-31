package com.portket.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Clock 빈 등록 — 시간 의존 로직(가격 변동률·YTD 계산 등) 의 단위 테스트 용이성 확보.
 *
 * 모든 도메인 로직의 "현재 시각" 은 KST 기준.
 * 테스트에서는 @Primary Clock 빈으로 override 하여 결정성 있는 검증 가능.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
