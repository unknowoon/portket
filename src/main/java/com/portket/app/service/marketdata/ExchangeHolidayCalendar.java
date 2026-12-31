package com.portket.app.service.marketdata;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Month;
import java.util.Set;

/**
 * 거래소별 최소 공휴일(정규장 전일 휴장) 셋.
 *
 * 왜 코드 상수인가: 거래일 판정을 Yahoo 실시간 신호(regularMarketTime/marketState)에
 * 의존하지 않기 위해서다. 실시간 신호 의존은 429/필드부재 시 거래일 판정이 실패해
 * 이력 write 가 skip 되는 데이터 손실 경로를 낳는다. 시장 공휴일을 코드에 박고 주말
 * 규칙과 합쳐 거래일을 자족적으로 판정하면 그 경로가 원천 차단된다.
 *
 * 보유 범위 밖(미인코딩) 연도는 주말-only 로 안전 저하한다. 이때 미인코딩 공휴일마다
 * 팬텀 1행이 남으나, 이는 현행 baseline(bare LocalDate.now())과 동일하며 데이터 손실은
 * 아니다(mostRecentTradingDayOnOrBefore 는 항상 실제 세션일을 스탬프).
 *
 * 인코딩 범위: NYSE=2025~2027(백필 1y 창이 과거로 닿는 2025 포함), KRX=2026·2027.
 * 반일장(early close, 1pm)은 세션이 열려 종가가 산출되므로 "휴장"이 아니다 → 셋에서
 * 제외(Black Friday·Christmas Eve 등).
 *
 * 출처
 *  - NYSE: ICE/NYSE 공식 "2025·2026·2027 Holiday and Early Closings Calendar".
 *  - KRX 2026: 확정 휴장일 안내(설날 2/16~18, 추석 9/24~26 등).
 *  - KRX 2027: 대한민국 공휴일/대체공휴일(음력 환산·요일 교차검증). 미확정 대체는
 *    확인된 것만 인코딩(미인코딩은 주말-only 저하 — 손실 아님).
 */
@Component
public class ExchangeHolidayCalendar {

    static final int NYSE_MIN_YEAR = 2025;
    static final int KRX_MIN_YEAR = 2026;
    static final int MAX_YEAR = 2027;

    /** NYSE(=NASDAQ/AMEX) 정규장 전일 휴장(full-day closures). 반일장 제외. */
    private static final Set<LocalDate> NYSE_HOLIDAYS = Set.of(
            // 2025
            LocalDate.of(2025, Month.JANUARY, 1),    // New Year's Day
            LocalDate.of(2025, Month.JANUARY, 20),   // Martin Luther King, Jr. Day
            LocalDate.of(2025, Month.FEBRUARY, 17),  // Washington's Birthday
            LocalDate.of(2025, Month.APRIL, 18),     // Good Friday
            LocalDate.of(2025, Month.MAY, 26),       // Memorial Day
            LocalDate.of(2025, Month.JUNE, 19),      // Juneteenth
            LocalDate.of(2025, Month.JULY, 4),       // Independence Day (금 — 당일 휴장)
            LocalDate.of(2025, Month.SEPTEMBER, 1),  // Labor Day
            LocalDate.of(2025, Month.NOVEMBER, 27),  // Thanksgiving Day
            LocalDate.of(2025, Month.DECEMBER, 25),  // Christmas Day
            // 2026
            LocalDate.of(2026, Month.JANUARY, 1),    // New Year's Day
            LocalDate.of(2026, Month.JANUARY, 19),   // Martin Luther King, Jr. Day
            LocalDate.of(2026, Month.FEBRUARY, 16),  // Washington's Birthday
            LocalDate.of(2026, Month.APRIL, 3),      // Good Friday
            LocalDate.of(2026, Month.MAY, 25),       // Memorial Day
            LocalDate.of(2026, Month.JUNE, 19),      // Juneteenth
            LocalDate.of(2026, Month.JULY, 3),       // Independence Day (observed; 7/4 = Sat)
            LocalDate.of(2026, Month.SEPTEMBER, 7),  // Labor Day
            LocalDate.of(2026, Month.NOVEMBER, 26),  // Thanksgiving Day
            LocalDate.of(2026, Month.DECEMBER, 25),  // Christmas Day
            // 2027
            LocalDate.of(2027, Month.JANUARY, 1),    // New Year's Day
            LocalDate.of(2027, Month.JANUARY, 18),   // Martin Luther King, Jr. Day
            LocalDate.of(2027, Month.FEBRUARY, 15),  // Washington's Birthday
            LocalDate.of(2027, Month.MARCH, 26),     // Good Friday
            LocalDate.of(2027, Month.MAY, 31),       // Memorial Day
            LocalDate.of(2027, Month.JUNE, 18),      // Juneteenth (observed; 6/19 = Sat)
            LocalDate.of(2027, Month.JULY, 5),       // Independence Day (observed; 7/4 = Sun)
            LocalDate.of(2027, Month.SEPTEMBER, 6),  // Labor Day
            LocalDate.of(2027, Month.NOVEMBER, 25),  // Thanksgiving Day
            LocalDate.of(2027, Month.DECEMBER, 24)   // Christmas Day (observed; 12/25 = Sat)
    );

    /**
     * KRX(=KOSPI/KOSDAQ) 정규장 전일 휴장. 주말과 겹치는 공휴일은 주말 규칙이 이미
     * 커버하므로 평일 휴장(및 대체공휴일)만 인코딩한다.
     */
    private static final Set<LocalDate> KRX_HOLIDAYS = Set.of(
            // 2026
            LocalDate.of(2026, Month.JANUARY, 1),     // 신정
            LocalDate.of(2026, Month.FEBRUARY, 16),   // 설날 연휴
            LocalDate.of(2026, Month.FEBRUARY, 17),   // 설날
            LocalDate.of(2026, Month.FEBRUARY, 18),   // 설날 연휴
            LocalDate.of(2026, Month.MARCH, 2),       // 삼일절 대체(3/1 = 일)
            LocalDate.of(2026, Month.MAY, 1),         // 근로자의 날
            LocalDate.of(2026, Month.MAY, 5),         // 어린이날
            LocalDate.of(2026, Month.MAY, 25),        // 부처님오신날 대체(5/24 = 일)
            LocalDate.of(2026, Month.AUGUST, 17),     // 광복절 대체(8/15 = 토)
            LocalDate.of(2026, Month.SEPTEMBER, 24),  // 추석 연휴
            LocalDate.of(2026, Month.SEPTEMBER, 25),  // 추석
            LocalDate.of(2026, Month.OCTOBER, 5),     // 개천절 대체(10/3 = 토)
            LocalDate.of(2026, Month.OCTOBER, 9),     // 한글날
            LocalDate.of(2026, Month.DECEMBER, 25),   // 성탄절
            LocalDate.of(2026, Month.DECEMBER, 31),   // 연말 휴장
            // 2027
            LocalDate.of(2027, Month.JANUARY, 1),     // 신정
            LocalDate.of(2027, Month.FEBRUARY, 8),    // 설날 연휴(2/7 설날 = 일)
            LocalDate.of(2027, Month.FEBRUARY, 9),    // 설날 대체
            LocalDate.of(2027, Month.MARCH, 1),       // 삼일절
            LocalDate.of(2027, Month.MAY, 5),         // 어린이날
            LocalDate.of(2027, Month.MAY, 13),        // 부처님오신날
            LocalDate.of(2027, Month.AUGUST, 16),     // 광복절 대체(8/15 = 일)
            LocalDate.of(2027, Month.SEPTEMBER, 14),  // 추석 연휴
            LocalDate.of(2027, Month.SEPTEMBER, 15),  // 추석
            LocalDate.of(2027, Month.SEPTEMBER, 16),  // 추석 연휴
            LocalDate.of(2027, Month.OCTOBER, 4),     // 개천절 대체(10/3 = 일)
            LocalDate.of(2027, Month.OCTOBER, 11),    // 한글날 대체(10/9 = 토)
            LocalDate.of(2027, Month.DECEMBER, 27),   // 성탄절 대체(12/25 = 토)
            LocalDate.of(2027, Month.DECEMBER, 31)    // 연말 휴장
    );

    /** 시장 공휴일 셋. 좌표 비대상(UPBIT/FOREX/null) 시장은 빈 셋. 대소문자 무시. */
    public Set<LocalDate> holidays(String market) {
        if (market == null) {
            return Set.of();
        }
        return switch (market.toUpperCase()) {
            case "NYSE", "NASDAQ", "AMEX" -> NYSE_HOLIDAYS;
            // 코스닥 글로벌·코넥스는 KRX 휴장 달력을 그대로 따른다.
            case "KOSPI", "KOSDAQ", "KOSDAQ GLOBAL", "KONEX" -> KRX_HOLIDAYS;
            default -> Set.of();
        };
    }

    /** 보유 최대 연도(포함). */
    public int maxYear() {
        return MAX_YEAR;
    }

    /**
     * 해당 시장·연도의 공휴일 데이터를 보유하는가. 범위 밖이면 주말-only 저하.
     * 좌표 비대상 시장(UPBIT/FOREX/null)은 공휴일 개념이 없어 항상 true(저하 아님).
     */
    public boolean coversYear(String market, int year) {
        if (market == null) {
            return true;
        }
        return switch (market.toUpperCase()) {
            case "NYSE", "NASDAQ", "AMEX" -> year >= NYSE_MIN_YEAR && year <= MAX_YEAR;
            case "KOSPI", "KOSDAQ", "KOSDAQ GLOBAL", "KONEX" -> year >= KRX_MIN_YEAR && year <= MAX_YEAR;
            default -> true;
        };
    }
}
