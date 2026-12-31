package com.portket.app.service.provider;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDate;
import java.time.ZoneId;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@DisplayName("Yahoo Finance Provider 지원 심볼 정규식 테스트")
class YahooFinancePriceProviderTest {

    private static final ZoneId NY = ZoneId.of("America/New_York");

    private RestTemplate restTemplate;
    private YahooFinancePriceProvider provider;

    @BeforeEach
    void setUp() {
        restTemplate = mock(RestTemplate.class);
        ObjectMapper objectMapper = new ObjectMapper();
        provider = new YahooFinancePriceProvider(restTemplate, objectMapper);
    }

    /** NY 거래일 date 를, 그 날 오전 9시(NY) 봉 timestamp(epoch seconds)로 변환한다. */
    private static long nyOpenEpoch(LocalDate date) {
        return date.atStartOfDay(NY).plusHours(9).toEpochSecond();
    }

    /** Yahoo chart JSON 을 timestamps × closes 로 조립한다(close 는 null 포함 가능). */
    private static String chartJson(List<Long> timestamps, List<Object> closes) throws Exception {
        Map<String, Object> quote = new HashMap<>();
        quote.put("close", closes);
        Map<String, Object> indicators = Map.of("quote", List.of(quote));
        Map<String, Object> result = new HashMap<>();
        result.put("timestamp", timestamps);
        result.put("indicators", indicators);
        Map<String, Object> chart = Map.of("result", List.of(result));
        Map<String, Object> root = Map.of("chart", chart);
        return new ObjectMapper().writeValueAsString(root);
    }

    private String datedChart(String symbol, String exchange, String currency, String zone,
                              List<Long> times, List<?> closes, List<?> volumes) throws Exception {
        Map<String, Object> meta = Map.of("symbol", symbol, "exchangeName", exchange,
                "currency", currency, "exchangeTimezoneName", zone,
                "dataGranularity", "1d", "instrumentType", "EQUITY");
        return new ObjectMapper().writeValueAsString(Map.of("chart", Map.of("result", List.of(Map.of(
                "meta", meta, "timestamp", times, "indicators", Map.of("quote",
                        List.of(Map.of("close", closes, "volume", volumes))))))));
    }

    @ParameterizedTest
    @CsvSource({"00088K.KS,00088K.KS,KSC", "0001A0.KQ,0001A0.KQ,KOE", "0123AB.KQ,0123AB.KQ,KOE",
            "ABR PRD,ABR-PD,NYQ", "XYZ PR A,XYZ-PA,ASE", "AGM A,AGM-A,NYQ", "AAA B,AAA-B,NYQ",
            "AAC U,AAC-UN,NYQ"})
    void exchangeCodesAreMappedOnlyForVerifiedDailyBars(String requested, String expected, String market)
            throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 28);
        boolean kr = market.startsWith("K");
        ZoneId zone = kr ? ZoneId.of("Asia/Seoul") : NY;
        long stamp = day.atTime(9, 30).atZone(zone).toEpochSecond();
        stubChart(datedChart(expected, market, kr ? "KRW" : "USD", zone.getId(),
                List.of(stamp), List.of(123), List.of(20)));
        assertThat(provider.supports(requested)).isFalse();
        assertThat(provider.getDailyCloses(List.of(requested), day, zone)).containsOnlyKeys(requested);
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(restTemplate).getForEntity(url.capture(), eq(String.class));
        assertThat(URI.create(url.getValue()).getPath()).endsWith("/" + expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"AAA PR", "AAA RT WI", "AAA WI", "CCC WS", "CCC PRXX", "AA /B",
            "123A.KS", "0001a0.KQ", "ABR  PRD", "AAA?x", "YAHOO:abc"})
    void doesNotGuessAtAmbiguousIssues(String symbol) {
        assertThat(provider.supportsDailyClose(symbol)).isFalse();
    }

    @Test
    void ignoresWrongInstrumentCurrencyTimezoneDuplicatesAndSuspensions() throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 28);
        ZoneId zone = ZoneId.of("Asia/Seoul");
        long t = day.atTime(9, 0).atZone(zone).toEpochSecond();
        String original = datedChart("00088K.KS", "KSC", "KRW", zone.getId(),
                List.of(t), List.of(12000), List.of(200));
        for (String incorrect : List.of(
                original.replace("00088K.KS", "000880.KS"), original.replace("KSC", "KOE"),
                original.replace("KRW", "USD"), original.replace("Seoul", "Tokyo"),
                original.replace("EQUITY", "MUTUALFUND"), original.replace("1d", "1h"),
                original.replace("[200]", "[0]"), original.replace("[200]", "[]"),
                original.replace("[12000]", "[null]"), "{}",
                datedChart("00088K.KS", "KSC", "KRW", zone.getId(), List.of(t, t), List.of(1, 2), List.of(1, 1)))) {
            stubChart(incorrect);
            assertThat(provider.getDailyCloses(List.of("00088K.KS"), day, zone)).isEmpty();
        }
    }

    private void stubChart(String json) {
        when(restTemplate.getForEntity(anyString(), eq(String.class)))
                .thenReturn(ResponseEntity.ok(json));
    }

    @ParameterizedTest
    @CsvSource({"BRK.A,BRK-A", "BRK.B,BRK-B", "BF.A,BF-A", "BF.B,BF-B",
            "YAHOO:BRK.B,BRK-B", "BRK-B,BRK-B", "005930.KS,005930.KS", "035420.KQ,035420.KQ",
            "YAHOO:BARC.L,BARC.L", "YAHOO:7203.T,7203.T"})
    void priceRequestNormalizesOnlyUsClassSharesAndKeepsTheOriginalMapKey(String requested, String expected) {
        String url = "https://query1.finance.yahoo.com/v8/finance/chart/" + expected;
        when(restTemplate.getForEntity(url, String.class)).thenReturn(ResponseEntity.ok(
                "{\"chart\":{\"result\":[{\"meta\":{\"regularMarketPrice\":100}}]}}"));

        assertThat(provider.getPrices(List.of(requested))).containsExactlyEntriesOf(Map.of(requested, new BigDecimal("100")));

        verify(restTemplate).getForEntity(url, String.class);
    }

    @ParameterizedTest
    @CsvSource({"BRK.A,BRK-A", "BRK.B,BRK-B", "BF.A,BF-A", "BF.B,BF-B"})
    void datedClassShareCloseIsReturnedUnderTheOriginalRequestedSymbol(String requested, String expected) throws Exception {
        LocalDate date = LocalDate.of(2026, 10, 1);
        stubChart(datedChart(expected, "NYQ", "USD", NY.getId(), List.of(nyOpenEpoch(date)), List.of(100.0), List.of(2)));

        Map<String, DailyClose> result = provider.getDailyCloses(List.of(requested), date, NY);

        assertThat(result).containsOnlyKeys(requested);
        assertThat(result.get(requested).date()).isEqualTo(date);
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(restTemplate).getForEntity(url.capture(), eq(String.class));
        assertThat(URI.create(url.getValue()).getPath()).endsWith("/" + expected);
    }

    @Test
    void historicalClassShareBackfillUsesTheProviderSymbol() throws Exception {
        LocalDate date = LocalDate.of(2026, 10, 1);
        stubChart(chartJson(List.of(nyOpenEpoch(date)), List.of(100.0)));

        assertThat(provider.getDailyHistory("BRK.B", "1y").closes()).hasSize(1);

        verify(restTemplate).getForEntity(
                "https://query1.finance.yahoo.com/v8/finance/chart/BRK-B?range=1y&interval=1d", String.class);
    }

    @Test
    void classShareQuoteKeepsItsRequestedSymbol() {
        when(restTemplate.getForEntity(any(URI.class), eq(String.class))).thenReturn(ResponseEntity.ok(
                "{\"chart\":{\"result\":[{\"meta\":{\"regularMarketPrice\":100}}]}}"));

        assertThat(provider.getQuote("YAHOO:BRK.B").symbol()).isEqualTo("BRK.B");

        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        verify(restTemplate).getForEntity(uri.capture(), eq(String.class));
        assertThat(uri.getValue().getPath()).endsWith("/BRK-B");
    }

    @ParameterizedTest
    @CsvSource({"AAPL,America/New_York", "005930.KS,Asia/Seoul"})
    void dailyCloseUsesRequestedWindowAndActualTimestampInTheMarketZone(String symbol, String zoneName) throws Exception {
        LocalDate requested = LocalDate.of(2026, 10, 1);
        ZoneId zone = ZoneId.of(zoneName);
        long open = requested.atStartOfDay(zone).plusHours(9).toEpochSecond();
        stubChart(datedChart(symbol, zone.equals(NY) ? "NMS" : "KSC", zone.equals(NY) ? "USD" : "KRW",
                zoneName, List.of(open - 86400, open, open + 86400), List.of(90.0, 100.0, 999.0), List.of(2, 3, 4)));

        Map<String, DailyClose> result = provider.getDailyCloses(List.of(symbol), requested, zone);

        assertThat(result.get(symbol).date()).isEqualTo(requested);
        assertThat(result.get(symbol).close()).isEqualByComparingTo("100.0");
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(restTemplate).getForEntity(url.capture(), eq(String.class));
        var parameters = UriComponentsBuilder.fromUriString(url.getValue()).build().getQueryParams();
        assertThat(parameters.getFirst("period1")).isEqualTo(Long.toString(requested.atStartOfDay(zone).toEpochSecond()));
        assertThat(parameters.getFirst("period2")).isEqualTo(Long.toString(requested.plusDays(1).atStartOfDay(zone).toEpochSecond()));
        assertThat(parameters.getFirst("interval")).isEqualTo("1d");
        assertThat(parameters).doesNotContainKey("range");
    }

    @Test
    void anotherDaysBarCannotStandInForMissingRequestedClose() throws Exception {
        LocalDate requested = LocalDate.of(2026, 10, 1);
        stubChart(datedChart("AAPL", "NMS", "USD", NY.getId(), List.of(nyOpenEpoch(requested.minusDays(1))), List.of(999.0), List.of(3)));

        assertThat(provider.getDailyCloses(List.of("AAPL"), requested, NY)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -1})
    void nonpositiveDailyCloseRemainsMissing(double close) throws Exception {
        LocalDate requested = LocalDate.of(2026, 10, 1);
        stubChart(datedChart("AAPL", "NMS", "USD", NY.getId(), List.of(nyOpenEpoch(requested)), List.of(close), List.of(3)));

        assertThat(provider.getDailyCloses(List.of("AAPL"), requested, NY)).isEmpty();
    }

    // ── 미국 거래소 단축코드 — 보강 정규식이 잡아야 하는 형태 ─────────────────────────────

    @ParameterizedTest(name = "미국 단축코드 [{0}] 는 supports true 여야 한다")
    @ValueSource(strings = {
            "MA",       // 2 글자
            "AAPL",     // 4 글자 (기존도 통과)
            "TSLA",     // 4 글자 (기존도 통과)
            "META",     // 4 글자 (기존도 통과)
            "BRK.B",    // 점 + 단일 알파벳 — 기존 정규식이 점 뒤 2자만 허용해 거부했던 케이스
            "BF.B",     // 점 + 단일 알파벳
            "RDS-A",    // 하이픈 + 단일 알파벳
            "BRK.A"     // 점 + 단일 알파벳 (designer 진단의 추정과 별개로 본 정규식이 통과시킴)
    })
    void 보강_정규식이_미국_단축코드를_통과시킨다(String symbol) {
        assertThat(provider.supports(symbol))
                .as("expected supports(%s) == true", symbol)
                .isTrue();
    }

    // ── 한국 ticker 의 .KS/.KQ 접미사 — buildSymbol 결과로 들어오는 형태 ──────────────

    @Test
    @DisplayName("한국 KOSPI 접미사 형태(005930.KS)는 supports true")
    void kospi_접미사_통과() {
        assertThat(provider.supports("005930.KS")).isTrue();
    }

    @Test
    @DisplayName("한국 KOSDAQ 접미사 형태(035420.KQ)는 supports true")
    void kosdaq_접미사_통과() {
        assertThat(provider.supports("035420.KQ")).isTrue();
    }

    // ── 거부 케이스 ─────────────────────────────────────────────────────────────

    @ParameterizedTest(name = "잘못된 형태 [{0}] 는 supports false 여야 한다")
    @ValueSource(strings = {
            "0700.HK",      // 홍콩
            "aapl",         // 소문자
            "AAPLEX.B",     // 6 글자 알파벳 + 접미사 — 미국 단축코드 한계 초과
            "TOO_LONG_TICKER", // 5 글자 한계 + 하이픈 한도 초과
            "12345.HK",     // 숫자로 시작하는 미지원 시장
            "AAPL.AAAA"     // 접미사 4 글자 — 1~3자 한도 초과
    })
    void 보강_정규식이_범위_밖_심볼을_거부한다(String symbol) {
        assertThat(provider.supports(symbol))
                .as("expected supports(%s) == false", symbol)
                .isFalse();
    }

    @Test
    @DisplayName("null 심볼은 supports false")
    void null_거부() {
        assertThat(provider.supports(null)).isFalse();
    }

    @Test
    @DisplayName("YAHOO: 접두사가 있으면 정규식과 무관하게 supports true")
    void yahoo_prefix_통로() {
        assertThat(provider.supports("YAHOO:anything-here")).isTrue();
    }

    // ── getDailyHistory 파싱·결측·카운트 ─────────────────────────────────────────

    @Test
    @DisplayName("일별 종가를 뉴욕 거래일 오름차순으로 파싱하고 rawPoints/nullSkipped 를 집계한다")
    void getDailyHistory_파싱_및_카운트() throws Exception {
        LocalDate d1 = LocalDate.of(2025, 6, 2);
        LocalDate d2 = LocalDate.of(2025, 6, 3);
        LocalDate d3 = LocalDate.of(2025, 6, 4);
        stubChart(chartJson(
                Arrays.asList(nyOpenEpoch(d1), nyOpenEpoch(d2), nyOpenEpoch(d3)),
                Arrays.asList(100.0, null, 102.5))); // 가운데 날은 종가 null → skip

        DailyHistory history = provider.getDailyHistory("AAPL", "1y");

        assertThat(history.rawPoints()).isEqualTo(3);
        assertThat(history.nullSkipped()).isEqualTo(1);
        assertThat(history.range()).isEqualTo("1y");
        assertThat(history.closes()).hasSize(2); // 불변식: closes == rawPoints - nullSkipped
        assertThat(history.closes().get(0).date()).isEqualTo(d1);
        assertThat(history.closes().get(0).close()).isEqualByComparingTo("100.0");
        assertThat(history.closes().get(1).date()).isEqualTo(d3);
        assertThat(history.closes().get(1).close()).isEqualByComparingTo("102.5");
    }

    @Test
    @DisplayName("range 가 null/blank 이면 1y 로 기본값 적용된다")
    void getDailyHistory_range_기본값() throws Exception {
        LocalDate d1 = LocalDate.of(2025, 6, 2);
        stubChart(chartJson(List.of(nyOpenEpoch(d1)), List.of(50.0)));

        assertThat(provider.getDailyHistory("AAPL", null).range()).isEqualTo("1y");
        assertThat(provider.getDailyHistory("AAPL", "  ").range()).isEqualTo("1y");
    }

    @Test
    @DisplayName("모든 종가가 null 이면 빈 시계열 예외로 실패한다(조용한 0 금지)")
    void getDailyHistory_전부결측_예외() throws Exception {
        LocalDate d1 = LocalDate.of(2025, 6, 2);
        stubChart(chartJson(
                Arrays.asList(nyOpenEpoch(d1), nyOpenEpoch(d1.plusDays(1))),
                Arrays.asList(null, null)));

        assertThatThrownBy(() -> provider.getDailyHistory("AAPL", "1y"))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("동일 뉴욕 거래일로 매핑되는 두 timestamp 는 provider 가 둘 다 반환한다(dedup 은 writer 책임)")
    void getDailyHistory_동일날짜_중복은_provider가_보존() throws Exception {
        LocalDate d = LocalDate.of(2025, 6, 2);
        long ts = nyOpenEpoch(d);
        // 같은 날 두 번(중복 timestamp) — provider 는 dedup 하지 않는다.
        stubChart(chartJson(Arrays.asList(ts, ts), Arrays.asList(100.0, 105.0)));

        DailyHistory history = provider.getDailyHistory("AAPL", "1y");

        assertThat(history.rawPoints()).isEqualTo(2);
        assertThat(history.nullSkipped()).isZero();
        assertThat(history.closes()).hasSize(2);
        assertThat(history.closes()).allSatisfy(dc -> assertThat(dc.date()).isEqualTo(d));
    }

    @Test
    @DisplayName("지원하지 않는 심볼은 IllegalArgumentException")
    void getDailyHistory_미지원심볼_예외() {
        assertThatThrownBy(() -> provider.getDailyHistory("aapl", "1y"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
