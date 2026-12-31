package com.portket.app.batch;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 배치 잡 공통 설정.
 *
 * <p>스케줄 on/off 를 프로퍼티로 둔 이유: 같은 잡 정의를 두 실행 모드가 공유한다.
 * 내장 스케줄 모드(기본)는 앱 안에서 트리거하고, 외부 실행 모드는 스케줄을 끈 채
 * 잡 하나만 돌리고 종료한다. 모드 전환에 코드 변경이 없어야 한다.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "batch")
public class BatchProperties {

    /** 수집 산출물을 두는 작업 디렉토리. 재시작 시 앞 스텝 산출물을 다시 읽으려면 프로세스 재기동을 견뎌야 한다. */
    private String workDir = "/tmp/portket-batch";

    private InstrumentCatalog instrumentCatalog = new InstrumentCatalog();
    private ExchangeRate exchangeRate = new ExchangeRate();
    private ClosingPrice closingPrice = new ClosingPrice();

    @Getter
    @Setter
    public static class InstrumentCatalog {

        private Scheduler scheduler = new Scheduler();

        /** 배치 프로세스에서 실행할 수 있는 수집기 명령을 지정한다. 시장과 기준일은 잡이 추가한다. */
        private String collectorCommand = "python3 -m collector";

        /** 수집기 프로세스의 타임아웃을 초 단위로 지정한다. */
        private int collectorTimeoutSeconds = 300;

        /** 수집 대상 시장. 시장마다 잡 인스턴스가 따로 생성된다. */
        private List<String> markets = List.of("KRX");

        /**
         * 적재 스텝에서 형식 오류로 건너뛸 수 있는 최대 줄 수.
         * 이 값을 넘으면 스텝을 실패시킨다 — 소스 구조 변경을 조용히 통과시키지 않기 위함.
         */
        private int loadSkipLimit = 50;

        /** 적재 청크 크기. */
        private int loadChunkSize = 500;

        /**
         * 종목 마스터에 올리지 않을 시장. 수집·적재는 그대로 하고 머지에서만 뺀다.
         *
         * <p>수집기는 거래소 단위가 아니라 {@code KRX} 처럼 뭉뚱그린 단위로 목록을 받아오므로
         * 특정 시장만 빼려면 받아온 뒤 걸러야 한다. 걸러내는 자리를 머지로 둔 이유는 원본
         * 보존이다 — 대기 테이블에는 남으므로 나중에 이 목록에서 빼면 다음 회차부터 올라온다.
         * 적재 단계에서 버리면 그 기간의 원본이 남지 않는다.
         */
        private List<String> excludedMarkets = List.of();
    }

    @Getter
    @Setter
    public static class ExchangeRate {
        private Scheduler scheduler = new Scheduler();
    }

    @Getter
    @Setter
    public static class ClosingPrice {

        private Group kr = new Group(List.of("KOSPI", "KOSDAQ", "KOSDAQ GLOBAL"));
        private Group us = new Group(List.of("NASDAQ", "NYSE", "AMEX"));

        /** 한 번에 커밋할 종목 수다. 페이지별로 처리하면 외부 조회 중 연결 점유 시간을 줄이고 완료한 페이지를 보존한다. */
        private int pageSize = 200;
    }

    /** 종가 반영 잡의 시장권역 하나. 켜고 끄기와 대상 시장을 권역마다 따로 둔다. */
    @Getter
    @Setter
    public static class Group {

        private Scheduler scheduler = new Scheduler();

        private List<String> markets = List.of();

        public Group() {
        }

        public Group(List<String> markets) {
            this.markets = markets;
        }
    }

    /**
     * 트리거 시각(cron)은 여기가 아니라 {@code @Scheduled} 의 프로퍼티 플레이스홀더가
     * 직접 읽는다(어노테이션 속성이라 런타임 객체로는 주입할 수 없다). 같은 키를 보므로
     * 설정 파일 상에서는 한 자리에 모인다 — batch.*.scheduler.cron.
     */
    @Getter
    @Setter
    public static class Scheduler {
        /** 내장 스케줄 트리거 활성화. 외부 실행 모드에서는 false 로 부팅한다. */
        private boolean enabled = true;
    }
}
