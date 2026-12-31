package com.portket.app.scheduler;

import com.portket.app.batch.BatchJobScheduler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 시각 기반 트리거는 거래소의 시간대를 명시한다. 미국 장 마감 시각은 서머타임에 따라 한국 시각과의 차이가 달라진다. */
@DisplayName("스케줄러 타임존 정책 회귀 방지")
class SchedulerTimezonePolicyTest {

    private static final List<Class<?>> TRIGGER_CLASSES =
            List.of(PriceUpdateScheduler.class, BatchJobScheduler.class);

    /** 이 서비스가 다루는 거래소의 시간대. 늘릴 때는 왜 그 시장이 필요한지 함께 남긴다. */
    private static final List<String> ALLOWED_ZONES = List.of("Asia/Seoul", "America/New_York");

    @Test
    @DisplayName("cron 기반 @Scheduled 메서드는 모두 거래소 시간대를 명시한다")
    void allCronScheduledMethods_declareExchangeZone() {
        for (Class<?> triggerClass : TRIGGER_CLASSES) {
            List<Method> cronMethods = cronScheduledMethods(triggerClass);

            assertThat(cronMethods)
                    .as("%s 에 cron 기반 @Scheduled 메서드가 최소 1개 있어야 함", triggerClass.getSimpleName())
                    .isNotEmpty();

            for (Method m : cronMethods) {
                Scheduled s = m.getAnnotation(Scheduled.class);
                assertThat(s.zone())
                        .as("%s.%s 의 zone 누락 또는 목록 밖 — 컨테이너 기본 시간대(UTC) 해석 위험",
                                triggerClass.getSimpleName(), m.getName())
                        .isIn(ALLOWED_ZONES);
            }
        }
    }

    @Test
    @DisplayName("미국 시장 종가 반영은 뉴욕 시간으로 돈다 — 서머타임을 프레임워크가 처리하게 둔다")
    void usClosingPriceTrigger_usesNewYorkZone() throws Exception {
        // KST 로 고정하면 3월·11월 전환 때 한 시간씩 어긋나 장중에 돌거나 늦게 돈다.
        Scheduled s = BatchJobScheduler.class
                .getDeclaredMethod("runUsClosingPriceUpdate")
                .getAnnotation(Scheduled.class);

        assertThat(s.zone()).isEqualTo("America/New_York");
    }

    @Test
    @DisplayName("배치 트리거는 잡 이름별로 분리되어 각각 독립적으로 끌 수 있다")
    void batchTriggers_areSeparatePerJob() {
        // 종목 카탈로그와 환율은 순서 의존이 없다. 한 트리거에 묶으면 하나가 실패할 때
        // 다른 하나까지 멈추거나, 한쪽만 끄는 운영 조치가 불가능해진다.
        assertThat(cronScheduledMethods(BatchJobScheduler.class))
                .as("배치 잡 트리거는 잡마다 별도 메서드여야 함")
                .hasSizeGreaterThanOrEqualTo(2);
    }

    private static List<Method> cronScheduledMethods(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(Scheduled.class))
                .filter(m -> !m.getAnnotation(Scheduled.class).cron().isEmpty())
                .toList();
    }
}
