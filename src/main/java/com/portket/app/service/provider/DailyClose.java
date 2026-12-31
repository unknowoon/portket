package com.portket.app.service.provider;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 일별 종가 한 점. provider 가 외부 시계열을 정규화해 내보내는 최소 단위.
 *
 * <p>저장소(price_history) 적재는 소비 측(백필 orchestrator + PriceService)이
 * 담당한다. 이 record 는 수집 형태만 정의하고 어떤 엔티티/테이블로 들어가는지는
 * 가정하지 않는다. 소비 측은 (날짜, 종가) 쌍을 그대로 받아 instrument_id 와 묶어 적재한다. 출처 시장이 있으면 종목 시장과 대조한다.</p>
 *
 * @param date  거래일 (미국은 America/New_York, 한국은 Asia/Seoul 기준)
 * @param close 종가 (통화 변환 전 원통화 기준 — USD 종목이면 USD)
 * @param sourceMarket 제공자가 확인한 시장. 거래소를 구분하지 않는 과거 조회는 null
 */
public record DailyClose(LocalDate date, BigDecimal close, String sourceMarket) {

    public DailyClose(LocalDate date, BigDecimal close) {
        this(date, close, null);
    }
}
