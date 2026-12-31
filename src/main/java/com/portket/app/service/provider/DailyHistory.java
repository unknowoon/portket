package com.portket.app.service.provider;

import java.util.List;

/**
 * getDailyHistory 의 확장 반환 계약 — 결측 노출용.
 *
 * <p>단순 {@code List<DailyClose>} 만으로는 "요청 대비 부분결측"(종가 null 로 건너뛴 날)을
 * coverage 로 드러낼 수 없어, backfill 이 silent success 로 둔갑할 수 있다. 그래서 야후가 준
 * 후보 거래일 수({@code rawPoints})와 null-close 로 건너뛴 일수({@code nullSkipped})를 함께 반환한다.</p>
 *
 * <p>불변식: {@code closes.size() == rawPoints - nullSkipped}.</p>
 *
 * @param closes      null-close skip 후 뉴욕 거래일 종가(오름차순)
 * @param rawPoints   Yahoo 후보 거래일 수(min(timestamp, close) 개수)
 * @param nullSkipped 종가 null 로 건너뛴 일수(부분결측 지표)
 * @param range       실제 사용한 range 표기("1y")
 */
public record DailyHistory(
        List<DailyClose> closes,
        int rawPoints,
        int nullSkipped,
        String range
) {
}
