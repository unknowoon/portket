package com.portket.app.batch.price;

import com.portket.app.dto.PriceUpdateResult;
import com.portket.app.service.PriceService;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 외부 스케줄러가 매시간 호출하는 가격 갱신 진입점.
 * 기존 스케줄러와 같은 시장과 서비스를 사용하고, 일부 실패도 프로세스 종료 코드로 알린다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "price.hourly-runner.enabled", havingValue = "true")
public class HourlyPriceUpdateRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final List<String> CONTINUOUS_MARKETS = List.of("UPBIT", "FOREX");
    private static final List<String> DISABLED_PROPERTIES = List.of(
            "app.scheduling.enabled", "price.scheduler.enabled", "spring.batch.job.enabled");

    private final PriceService priceService;
    private final MeterRegistry meterRegistry;
    private final Environment environment;
    private int exitCode = 1;

    @PostConstruct
    void validateExecutionMode() {
        // 빈 생성 단계에서 검사해야 ApplicationRunner 또는 @Scheduled 작업이 시작되기 전에
        // 잘못된 실행 모드를 거절할 수 있다. 평소 웹 부팅에는 opt-in 빈 자체가 등록되지 않는다.
        if (!"none".equalsIgnoreCase(environment.getProperty("spring.main.web-application-type"))) {
            throw new IllegalStateException("Hourly price runner requires spring.main.web-application-type=none");
        }
        for (String property : DISABLED_PROPERTIES) {
            if (!Boolean.FALSE.equals(environment.getProperty(property, Boolean.class))) {
                throw new IllegalStateException("Hourly price runner requires " + property + "=false");
            }
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        exitCode = 1;
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            PriceUpdateResult result = priceService.updatePricesByMarkets(CONTINUOUS_MARKETS);
            meterRegistry.counter("price.update.symbol", "result", "success", "group", "CONTINUOUS")
                    .increment(result.getSuccessCount());
            meterRegistry.counter("price.update.symbol", "result", "failure", "group", "CONTINUOUS")
                    .increment(result.getTotalCount() - result.getSuccessCount());
            exitCode = result.isSuccess() && result.getSuccessCount() == result.getTotalCount() ? 0 : 1;
            log.info("Hourly price update completed: {}/{} successful, exitCode={}",
                    result.getSuccessCount(), result.getTotalCount(), exitCode);
        } catch (Exception e) {
            meterRegistry.counter("price.update.job.aborted", "job", "hourly").increment();
            log.error("Hourly price update failed");
        } finally {
            long elapsedNanos = sample.stop(meterRegistry.timer("price.update.job", "job", "hourly"));
            log.info("Hourly price update elapsedMs={}", TimeUnit.NANOSECONDS.toMillis(elapsedNanos));
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }
}
