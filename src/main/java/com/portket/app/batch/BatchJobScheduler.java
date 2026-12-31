package com.portket.app.batch;

import com.portket.app.batch.exchange.ExchangeRateCollectJobConfig;
import com.portket.app.batch.instrument.InstrumentCatalogSyncJobConfig;
import com.portket.app.batch.price.ClosingPriceUpdateJobConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 내장 스케줄 트리거. 외부 오케스트레이터 없이 배치가 자족적으로 돌게 하는 실행 주체다.
 *
 * <p>외부 실행 모드로 옮길 때는 이 트리거를 끄고(batch.*.scheduler.enabled=false)
 * 같은 잡을 프로세스로 띄운다. 잡 정의는 손대지 않는다.
 *
 * <p>같은 (시장, 기준일) 로 이미 완료된 잡은 프레임워크가 재실행을 거부한다. 하루 한 번을
 * 보장하는 장치이므로 예외를 삼키고 로그만 남긴다 — 실패가 아니라 정상 흐름이다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class BatchJobScheduler {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private final JobLauncher jobLauncher;

    // 타입이 Job 인 빈이 여럿이므로 필드명으로 구분된다. 필드명은 각 잡 설정의 @Bean 메서드명과
    // 같아야 하며, 그 값이 곧 JOB_NAME 상수다.
    private final Job instrumentCatalogSyncJob;
    private final Job exchangeRateCollectJob;
    private final Job krClosingPriceUpdateJob;
    private final Job usClosingPriceUpdateJob;

    private final BatchProperties properties;

    /** 카탈로그를 먼저 동기화해 새 종목도 같은 날 평가에 포함한다. */
    @Scheduled(cron = "${batch.instrument-catalog.scheduler.cron:0 0 3 * * *}", zone = "Asia/Seoul")
    public void runInstrumentCatalogSync() {
        if (!properties.getInstrumentCatalog().getScheduler().isEnabled()) {
            return;
        }
        String bizDate = LocalDate.now(KST).toString();
        for (String market : properties.getInstrumentCatalog().getMarkets()) {
            JobParameters params = new JobParametersBuilder()
                    .addString(InstrumentCatalogSyncJobConfig.PARAM_MARKET, market)
                    .addString(InstrumentCatalogSyncJobConfig.PARAM_BIZ_DATE, bizDate)
                    .toJobParameters();
            launch(instrumentCatalogSyncJob, params, "instrument-catalog-sync market=" + market);
        }
    }

    /** 환율을 하루 한 번 수집한다. */
    @Scheduled(cron = "${batch.exchange-rate.scheduler.cron:0 0 8 * * *}", zone = "Asia/Seoul")
    public void runExchangeRateCollect() {
        if (!properties.getExchangeRate().getScheduler().isEnabled()) {
            return;
        }
        JobParameters params = new JobParametersBuilder()
                .addString(ExchangeRateCollectJobConfig.PARAM_BIZ_DATE, LocalDate.now(KST).toString())
                .toJobParameters();
        launch(exchangeRateCollectJob, params, "exchange-rate-collect");
    }

    /**
     * 한국 시장 종가 반영 — 평일 16:00 KST.
     *
     * <p>정규장 마감(15:30)에서 30분 뒤다. 마감 직후 값이 확정되기까지의 여유이자,
     * 종목 카탈로그(03:00)·환율(08:00) 과 시각이 겹치지 않는 자리다.
     */
    @Scheduled(cron = "${batch.closing-price.kr.scheduler.cron:0 0 16 * * MON-FRI}", zone = "Asia/Seoul")
    public void runKrClosingPriceUpdate() {
        if (!properties.getClosingPrice().getKr().getScheduler().isEnabled()) {
            return;
        }
        JobParameters params = new JobParametersBuilder()
                .addString(ClosingPriceUpdateJobConfig.PARAM_BIZ_DATE, LocalDate.now(KST).toString())
                .toJobParameters();
        launch(krClosingPriceUpdateJob, params, "kr-closing-price");
    }

    /**
     * 미국 시장 종가 반영 — 평일 17:00 뉴욕 시간.
     *
     * <p>트리거 시간대를 뉴욕으로 두는 이유는 서머타임이다. KST 로 고정하면 3월과 11월에
     * 한 시간씩 어긋나 장중에 돌거나 한 시간 늦게 돈다. 기준일자도 뉴욕 날짜로 잡는다 —
     * 이 시각은 한국에서 이미 다음 날 새벽이라 KST 날짜를 쓰면 라벨이 하루 밀린다.
     */
    @Scheduled(cron = "${batch.closing-price.us.scheduler.cron:0 0 17 * * MON-FRI}", zone = "America/New_York")
    public void runUsClosingPriceUpdate() {
        if (!properties.getClosingPrice().getUs().getScheduler().isEnabled()) {
            return;
        }
        JobParameters params = new JobParametersBuilder()
                .addString(ClosingPriceUpdateJobConfig.PARAM_BIZ_DATE, LocalDate.now(NEW_YORK).toString())
                .toJobParameters();
        launch(usClosingPriceUpdateJob, params, "us-closing-price");
    }

    private void launch(Job job, JobParameters params, String label) {
        try {
            var execution = jobLauncher.run(job, params);
            log.info("Batch job finished");
        } catch (JobInstanceAlreadyCompleteException e) {
            log.info("Skipping an already completed job");
        } catch (Exception e) {
            // 스케줄 스레드로 예외가 전파되면 이후 트리거가 죽는다. 여기서 끊고 실행 이력에 남긴다.
            log.error("Batch job launch failed");
        }
    }
}
