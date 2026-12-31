package com.portket.app.scheduler;

import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.PriceService;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 마감 개념이 없는 시장(크립토·환율)의 가격을 주기적으로 갱신하는 스케줄러.
 *
 * <p>주식은 여기서 다루지 않는다. 한국·미국이 각자 마감 뒤에 도는 종가 반영 배치로 옮겼다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
    value = "price.scheduler.enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class PriceUpdateScheduler {

    /**
     * 마감 개념이 없어 주기 갱신이 필요한 시장. 주식은 여기에 없다 — 시장별 종가 반영 잡이 맡는다.
     */
    private static final List<String> CONTINUOUS_MARKETS = List.of("UPBIT", "FOREX");

    private final PriceService priceService;
    private final MeterRegistry meterRegistry;

    @Value("${price.scheduler.hourly.enabled:true}")
    private boolean hourlyEnabled;

    @Value("${price.scheduler.development.enabled:false}")
    private boolean developmentEnabled;

    private Counter symbolSuccessCounter;
    private Counter symbolFailureCounter;

    /** 같은 이름의 지표는 태그 키가 같아야 하므로 종가 배치와 동일한 태그를 쓴다. */
    private static final String CONTINUOUS_GROUP = "CONTINUOUS";

    @PostConstruct
    void initMetrics() {
        symbolSuccessCounter = meterRegistry.counter(
                "price.update.symbol", "result", "success", "group", CONTINUOUS_GROUP);
        symbolFailureCounter = meterRegistry.counter(
                "price.update.symbol", "result", "failure", "group", CONTINUOUS_GROUP);
    }

    /** 가상자산과 환율을 매시간 갱신한다. 주식 종가는 각 거래소의 장이 끝난 뒤 별도 배치에서 처리한다. */
    @Scheduled(cron = "0 0 * * * *", zone = "Asia/Seoul")
    public void updatePricesHourly() {
        if (!hourlyEnabled) {
            return;
        }

        runPriceJob("hourly");
    }


    /**
     * 개발/테스트용 - 매 2분마다 실행
     * 프로덕션에서는 비활성화되어야 함
     */
    @Scheduled(fixedRate = 120000) // 2분
    public void updatePricesForDevelopment() {
        if (!developmentEnabled) {
            return;
        }

        runPriceJob("development");
    }

    private void runPriceJob(String jobName) {
        log.info("Scheduled price update started");
        Timer.Sample sample = Timer.start(meterRegistry);

        try {
            PriceUpdateResult result = priceService.updatePricesByMarkets(CONTINUOUS_MARKETS);
            log.info("Scheduled price update completed");

            symbolSuccessCounter.increment(result.getSuccessCount());
            symbolFailureCounter.increment(result.getTotalCount() - result.getSuccessCount());

            if (!result.isSuccess()) {
                log.warn("Some prices were unavailable");
            }
        } catch (Exception e) {
            log.error("Price update failed");
            meterRegistry.counter("price.update.job.aborted", "job", jobName).increment();
        } finally {
            // 잡 단위 latency — job 태그로 trading-hours/hourly/development 구분
            sample.stop(meterRegistry.timer("price.update.job", "job", jobName));
        }
    }
}
