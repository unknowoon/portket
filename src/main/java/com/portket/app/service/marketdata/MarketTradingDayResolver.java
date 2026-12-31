package com.portket.app.service.marketdata;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 시장(거래소) → 현지 타임존 매핑 + 거래일 판정 + price_history write 좌표 리졸버.
 *
 * price_history 하루치 종가 행의 날짜 키를, 서버 UTC 달력일이 아니라 거래소 현지
 * 거래일(미국=America/New_York, 한국=Asia/Seoul)로 통일하기 위한 좌표 산출기.
 * 크립토(UPBIT)·환율(FOREX) 등 좌표 비대상은 zoneOf empty → 주입 Clock 기준
 * LocalDate.now(clock)(KST) — 읽기측 todayIn 과 동일 좌표(이력 write 중단 없음).
 *
 * 결정성 원칙: 주입 Clock 을 시장 존으로 rebase 한다
 * (LocalDate.ofInstant(clock.instant(), zone)). LocalDate.now(zone) 을 쓰면 고정 Clock 이
 * 무시되어 단위 테스트가 비결정적이 되므로 present 분기에서는 절대 사용하지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MarketTradingDayResolver {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    /** 연속 비거래일이 현실적으로 없는 상한(무한루프 방어). */
    private static final int MAX_BACKTRACK_DAYS = 30;

    private final ExchangeHolidayCalendar holidayCalendar;

    /** 캘린더 미보유 (market,year) 경고 1회 기록 — 시간별 스케줄러의 로그 스팸 방지. */
    private final Set<String> warnedUncoveredYears = ConcurrentHashMap.newKeySet();

    /** 시장 → 거래소 현지 타임존. 좌표 비대상(UPBIT/FOREX/null 등)은 empty. 대소문자 무시. */
    public Optional<ZoneId> zoneOf(String market) {
        if (market == null) {
            return Optional.empty();
        }
        return switch (market.toUpperCase()) {
            case "NASDAQ", "NYSE", "AMEX" -> Optional.of(NEW_YORK);
            // 코스닥 글로벌·코넥스도 KRX 안에서 같은 달력으로 열고 닫는다. 빠져 있으면 좌표
            // 비대상으로 떨어져 가격 이력 날짜가 KST 달력일로 찍히고, 휴장일에 팬텀 행이 생긴다.
            case "KOSPI", "KOSDAQ", "KOSDAQ GLOBAL", "KONEX" -> Optional.of(SEOUL);
            default -> Optional.empty();
        };
    }

    /**
     * 거래일 판정: 주말(토·일) 아님 AND 시장 공휴일 셋에 없음.
     * 캘린더 미보유 연도(범위 밖)면 주말만 판정(안전 저하 — 공휴일 미필터).
     */
    public boolean isTradingDay(String market, LocalDate d) {
        DayOfWeek dow = d.getDayOfWeek();
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
            return false;
        }
        if (!holidayCalendar.coversYear(market, d.getYear())) {
            warnUncoveredYearOnce(market, d.getYear());
            return true; // 범위 밖 — 주말-only 저하
        }
        return !holidayCalendar.holidays(market).contains(d);
    }

    private void warnUncoveredYearOnce(String market, int year) {
        String key = (market == null ? "?" : market.toUpperCase()) + ":" + year;
        if (warnedUncoveredYears.add(key)) {
            log.warn("공휴일 정보가 없어 주말만 제외합니다.");
        }
    }

    /** d 이하(≤)의 가장 최근 거래일. 항상 실제 세션일을 반환(팬텀 date 미생성). */
    public LocalDate mostRecentTradingDayOnOrBefore(String market, LocalDate d) {
        LocalDate cursor = d;
        int guard = 0;
        while (!isTradingDay(market, cursor)) {
            cursor = cursor.minusDays(1);
            if (++guard > MAX_BACKTRACK_DAYS) {
                break; // 방어: 연속 비거래일 30일 초과는 캘린더 오류 — 무한루프 회피
            }
        }
        return cursor;
    }

    /**
     * price_history write 좌표를 결정한다. 반환값은 항상 존재(Optional 아님) — 이 슬라이스는
     * write-skip 게이트를 두지 않는다(어떤 시장도 이력 write 를 건너뛰지 않음).
     *
     *  - zoneOf empty(UPBIT/FOREX) → LocalDate.now(clock)(KST). 읽기측 todayIn 과 같은 좌표 —
     *    시스템 존 의존(bare now)은 배포 TZ 미고정 시 read/write 날짜가 자정 경계에서 갈라진다.
     *  - present(US/KR) → clock 을 존으로 rebase 한 그날(marketToday) 이하 가장 최근 거래일.
     */
    public LocalDate resolveWriteDate(String market, Clock clock) {
        Optional<ZoneId> zone = zoneOf(market);
        if (zone.isEmpty()) {
            return LocalDate.now(clock); // 크립토·FX: 읽기측과 동일한 주입 Clock(KST) 좌표
        }
        LocalDate marketToday = LocalDate.ofInstant(clock.instant(), zone.get());
        return mostRecentTradingDayOnOrBefore(market, marketToday);
    }

    /**
     * 읽기측 앵커용 시장 인지 today.
     *  - present(US/KR) → clock 을 존으로 rebase 한 현지 date(LocalDate.now(zone) 금지).
     *  - empty(크립토·FX) → LocalDate.now(clock)(KST).
     */
    public LocalDate todayIn(String market, Clock clock) {
        return zoneOf(market)
                .map(zone -> LocalDate.ofInstant(clock.instant(), zone))
                .orElseGet(() -> LocalDate.now(clock));
    }

    /**
     * [startInclusive, endExclusive) 구간의 거래일 수. 좌표 대상 시장(US/KR)용 —
     * 백필의 "완비 종목 스킵" 판정이 소비한다.
     *
     * 구간에 캘린더 미보유 연도가 끼면 empty 를 반환한다. 부정확한 기대치로 완비를
     * 오판해 결측 종목을 스킵하는 쪽(데이터 갭 영구화)이 재수집 낭비보다 나쁘기 때문에,
     * 확신이 없으면 "카운트 불가"로 답하고 호출측이 스킵 없이 진행하게 한다.
     */
    public OptionalInt exactTradingDayCount(String market, LocalDate startInclusive, LocalDate endExclusive) {
        if (!startInclusive.isBefore(endExclusive)) {
            return OptionalInt.of(0);
        }
        for (int y = startInclusive.getYear(); y <= endExclusive.minusDays(1).getYear(); y++) {
            if (!holidayCalendar.coversYear(market, y)) {
                return OptionalInt.empty();
            }
        }
        int count = 0;
        for (LocalDate d = startInclusive; d.isBefore(endExclusive); d = d.plusDays(1)) {
            if (isTradingDay(market, d)) {
                count++;
            }
        }
        return OptionalInt.of(count);
    }
}
