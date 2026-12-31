package com.portket.app.service.marketdata;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MarketTradingDayResolver 순수 단위 테스트 — 실제 리졸버 + 실제 캘린더(Mockito 불필요).
 *
 * resolveWriteDate/todayIn 의 present 분기는 고정 Clock 을 시장 존으로 rebase 하므로,
 * 고정 Instant 주입만으로 결정성 있게 검증된다(LocalDate.now(zone) 이었다면 불가능).
 */
@DisplayName("MarketTradingDayResolver - 시장 인지 거래일 좌표")
class MarketTradingDayResolverTest {

    private MarketTradingDayResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new MarketTradingDayResolver(new ExchangeHolidayCalendar());
    }

    @Nested
    @DisplayName("zoneOf - 시장→타임존 매핑")
    class ZoneMapping {
        @Test
        @DisplayName("미국 거래소(NASDAQ/NYSE/AMEX)는 America/New_York, 대소문자 무시")
        void us() {
            assertThat(resolver.zoneOf("NASDAQ")).contains(ZoneId.of("America/New_York"));
            assertThat(resolver.zoneOf("NYSE")).contains(ZoneId.of("America/New_York"));
            assertThat(resolver.zoneOf("amex")).contains(ZoneId.of("America/New_York"));
        }

        @Test
        @DisplayName("한국 거래소(KOSPI/KOSDAQ)는 Asia/Seoul")
        void kr() {
            assertThat(resolver.zoneOf("KOSPI")).contains(ZoneId.of("Asia/Seoul"));
            assertThat(resolver.zoneOf("kosdaq")).contains(ZoneId.of("Asia/Seoul"));
        }

        @Test
        @DisplayName("크립토(UPBIT)·환율(FOREX)·null 은 좌표 비대상 empty")
        void nonTarget() {
            assertThat(resolver.zoneOf("UPBIT")).isEmpty();
            assertThat(resolver.zoneOf("FOREX")).isEmpty();
            assertThat(resolver.zoneOf(null)).isEmpty();
        }
    }

    @Nested
    @DisplayName("isTradingDay - 주말·공휴일 판정")
    class TradingDay {
        @Test
        @DisplayName("평일(수)은 거래일")
        void weekday() {
            assertThat(resolver.isTradingDay("NASDAQ", LocalDate.of(2026, 7, 1))).isTrue();
        }

        @Test
        @DisplayName("주말(토·일)은 비거래일")
        void weekend() {
            assertThat(resolver.isTradingDay("NASDAQ", LocalDate.of(2026, 7, 4))).isFalse(); // 토
            assertThat(resolver.isTradingDay("NASDAQ", LocalDate.of(2026, 7, 5))).isFalse(); // 일
        }

        @Test
        @DisplayName("NYSE 공휴일(2026-12-25 성탄절, 평일)은 비거래일")
        void nyseHoliday() {
            assertThat(resolver.isTradingDay("NYSE", LocalDate.of(2026, 12, 25))).isFalse();
        }

        @Test
        @DisplayName("KRX 공휴일(2026-10-09 한글날, 평일)은 비거래일")
        void krxHoliday() {
            assertThat(resolver.isTradingDay("KOSPI", LocalDate.of(2026, 10, 9))).isFalse();
        }

        @Test
        @DisplayName("캘린더 범위 밖 연도는 주말만 판정(공휴일 미필터 안전 저하)")
        void outOfRangeDegradesToWeekendOnly() {
            // 2024 는 미인코딩 — 성탄절(평일)이라도 거래일로 저하(팬텀 최대 1행, 손실 아님)
            assertThat(resolver.isTradingDay("NYSE", LocalDate.of(2024, 12, 25))).isTrue();  // 수
            assertThat(resolver.isTradingDay("NYSE", LocalDate.of(2024, 12, 28))).isFalse(); // 토(주말은 여전히 제외)
        }

        @Test
        @DisplayName("NYSE 는 2025 를 보유(백필 1y 창) — 2025 성탄절은 비거래일, KRX 2025 는 미보유 저하")
        void nyse2025CoveredKrxNot() {
            // 2025-12-25(목): NYSE 는 캘린더 보유 → 휴장, KRX 는 2025 미보유 → 주말-only 저하로 거래일 판정
            assertThat(resolver.isTradingDay("NYSE", LocalDate.of(2025, 12, 25))).isFalse();
            assertThat(resolver.isTradingDay("KOSPI", LocalDate.of(2025, 12, 25))).isTrue();
        }
    }

    @Nested
    @DisplayName("exactTradingDayCount - 완비 스킵용 기대 거래일 수")
    class ExactTradingDayCount {
        @Test
        @DisplayName("보유 연도 구간은 주말·공휴일을 제외한 정확한 거래일 수를 센다")
        void exactCountWithinCoveredYears() {
            // [2026-06-29 월, 2026-07-04) — 7/3 금은 Independence 관측 휴장 → 6/29,30, 7/1,2 = 4일
            assertThat(resolver.exactTradingDayCount(
                    "NYSE", LocalDate.of(2026, 6, 29), LocalDate.of(2026, 7, 4)))
                    .hasValue(4);
        }

        @Test
        @DisplayName("구간에 캘린더 미보유 연도가 끼면 empty(완비 오판으로 인한 스킵 방지)")
        void uncoveredYearInRangeReturnsEmpty() {
            assertThat(resolver.exactTradingDayCount(
                    "NYSE", LocalDate.of(2024, 12, 30), LocalDate.of(2025, 1, 3)))
                    .isEmpty();
        }

        @Test
        @DisplayName("빈 구간(start >= end)은 0")
        void emptyRangeIsZero() {
            assertThat(resolver.exactTradingDayCount(
                    "NYSE", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 1)))
                    .hasValue(0);
        }
    }

    @Nested
    @DisplayName("mostRecentTradingDayOnOrBefore")
    class MostRecent {
        @Test
        @DisplayName("토요일 입력 → 직전 금요일")
        void saturdayToFriday() {
            assertThat(resolver.mostRecentTradingDayOnOrBefore("NASDAQ", LocalDate.of(2026, 7, 11)))
                    .isEqualTo(LocalDate.of(2026, 7, 10)); // 7/11 토 → 7/10 금
        }

        @Test
        @DisplayName("공휴일+주말 연쇄 입력 → 건너뛰고 직전 실제 세션일")
        void holidayChainToPrevSession() {
            // 7/4 토 → 7/3 금(Independence 관측 휴장) → 7/2 목(세션)
            assertThat(resolver.mostRecentTradingDayOnOrBefore("NYSE", LocalDate.of(2026, 7, 4)))
                    .isEqualTo(LocalDate.of(2026, 7, 2));
        }

        @Test
        @DisplayName("거래일 입력 → 그대로 반환")
        void tradingDayUnchanged() {
            assertThat(resolver.mostRecentTradingDayOnOrBefore("NASDAQ", LocalDate.of(2026, 7, 1)))
                    .isEqualTo(LocalDate.of(2026, 7, 1));
        }
    }

    @Nested
    @DisplayName("resolveWriteDate - 고정 Clock 결정성 분기")
    class ResolveWriteDate {
        @Test
        @DisplayName("크립토(UPBIT) empty → 주입 Clock(KST) 기준 date (시스템 존 비의존)")
        void cryptoUsesInjectedClock() {
            // 2026-07-01T02:00Z = KST 11:00 → 7/1. 시스템 존이 무엇이든 결과가 같아야 한다.
            Clock clock = Clock.fixed(Instant.parse("2026-07-01T02:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.resolveWriteDate("UPBIT", clock)).isEqualTo(LocalDate.of(2026, 7, 1));
        }

        @Test
        @DisplayName("크립토 write 날짜와 읽기측 todayIn 이 같은 좌표를 가리킨다(자정 경계 불일치 제거)")
        void cryptoWriteReadSameCoordinate() {
            // 2026-07-01T20:00Z = KST 7/2 05:00 — UTC 벽시계(7/1)와 KST(7/2)가 갈라지는 구간
            Clock clock = Clock.fixed(Instant.parse("2026-07-01T20:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.resolveWriteDate("UPBIT", clock))
                    .isEqualTo(resolver.todayIn("UPBIT", clock))
                    .isEqualTo(LocalDate.of(2026, 7, 2));
        }

        @Test
        @DisplayName("US present → clock 을 뉴욕으로 rebase 한 세션일")
        void usRebasesToNewYorkSession() {
            // 2026-07-02T02:00Z = 뉴욕 2026-07-01 22:00 EDT(수) → 거래일 7/1
            Clock clock = Clock.fixed(Instant.parse("2026-07-02T02:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.resolveWriteDate("NASDAQ", clock)).isEqualTo(LocalDate.of(2026, 7, 1));
        }

        @Test
        @DisplayName("US present - 뉴욕 주말 시각 → 직전 실제 세션일(금요일 휴장 건너뜀)")
        void usWeekendBacksToPrevSession() {
            // 2026-07-05T12:00Z = 뉴욕 2026-07-05 08:00 EDT(일) → 직전 세션 7/2(목) (7/3 금 휴장)
            Clock clock = Clock.fixed(Instant.parse("2026-07-05T12:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.resolveWriteDate("NYSE", clock)).isEqualTo(LocalDate.of(2026, 7, 2));
        }

        @Test
        @DisplayName("KR present → clock 을 서울로 rebase 한 세션일")
        void krRebasesToSeoulSession() {
            // 2026-07-01T00:00Z = 서울 2026-07-01 09:00(수) → 거래일 7/1
            Clock clock = Clock.fixed(Instant.parse("2026-07-01T00:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.resolveWriteDate("KOSPI", clock)).isEqualTo(LocalDate.of(2026, 7, 1));
        }
    }

    @Nested
    @DisplayName("todayIn - 읽기측 앵커")
    class TodayIn {
        @Test
        @DisplayName("US present → 뉴욕 date (clock rebase, LocalDate.now(zone) 아님)")
        void usNewYorkDate() {
            // 2026-07-02T02:00Z = 뉴욕 2026-07-01(전일)
            Clock clock = Clock.fixed(Instant.parse("2026-07-02T02:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.todayIn("NASDAQ", clock)).isEqualTo(LocalDate.of(2026, 7, 1));
        }

        @Test
        @DisplayName("크립토 empty → LocalDate.now(clock) (KST)")
        void cryptoKstDate() {
            // 2026-07-01T20:00Z = 서울 2026-07-02 05:00 → KST date 7/2
            Clock clock = Clock.fixed(Instant.parse("2026-07-01T20:00:00Z"), ZoneId.of("Asia/Seoul"));
            assertThat(resolver.todayIn("UPBIT", clock)).isEqualTo(LocalDate.of(2026, 7, 2));
        }
    }
}
