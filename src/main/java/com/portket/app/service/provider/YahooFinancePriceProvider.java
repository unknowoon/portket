package com.portket.app.service.provider;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Yahoo Finance API를 통한 주식 시세 Provider
 * 무료 비공식 API 사용 (API 키 불필요)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class YahooFinancePriceProvider implements PriceProvider {

    private static final String YAHOO_PREFIX = "YAHOO:";
    private static final String API_URL = "https://query1.finance.yahoo.com/v8/finance/chart/";
    
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public boolean supports(String symbol) {
        // YAHOO: 접두사 통로
        if (symbol != null && symbol.startsWith(YAHOO_PREFIX)) {
            return true;
        }
        if (symbol == null) {
            return false;
        }
        return symbol.matches("^[A-Z]{1,5}([.-][A-Z0-9]{1,3})?$")
            || symbol.matches("^[0-9]+\\.(KS|KQ)$");
    }

    @Override
    @Retry(name = "yahooFinance")
    @CircuitBreaker(name = "yahooFinance")
    public BigDecimal getPrice(String symbol) {
        if (!supports(symbol)) {
            throw new IllegalArgumentException("Unsupported symbol: " + symbol);
        }

        try {
            String ticker = extractTicker(symbol);
            String url = API_URL + ticker;
            
            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
            Map<String, Object> data = objectMapper.readValue(
                response.getBody(), 
                new TypeReference<Map<String, Object>>() {}
            );
            
            Map<String, Object> chart = (Map<String, Object>) data.get("chart");
            List<Map<String, Object>> results = (List<Map<String, Object>>) chart.get("result");
            
            if (!results.isEmpty()) {
                Map<String, Object> result = results.get(0);
                Map<String, Object> meta = (Map<String, Object>) result.get("meta");
                Object priceObj = meta.get("regularMarketPrice");
                
                if (priceObj != null) {
                    return new BigDecimal(priceObj.toString());
                }
            }
            
            throw new RuntimeException("No price data found for: " + symbol);
        } catch (Exception e) {
            log.error("Price unavailable");
            throw new RuntimeException("Failed to get price for " + symbol, e);
        }
    }

    @Override
    public Map<String, BigDecimal> getPrices(List<String> symbols) {
        List<String> supportedSymbols = symbols.stream()
            .filter(this::supports)
            .collect(Collectors.toList());
        
        if (supportedSymbols.isEmpty()) {
            return new HashMap<>();
        }
        
        Map<String, BigDecimal> prices = new HashMap<>();
        
        // Yahoo Finance API는 일괄 조회를 지원하지 않으므로 개별 요청
        for (String symbol : supportedSymbols) {
            try {
                BigDecimal price = getPrice(symbol);
                prices.put(symbol, price);
                
                // API 제한을 위해 약간의 지연
                Thread.sleep(100);
            } catch (Exception e) {
                log.warn("Price unavailable");
            }
        }
        
        return prices;
    }

    private static final Pattern KOREAN_CLOSE = Pattern.compile("[0-9]{4}[A-Z0-9]{2}\\.(KS|KQ)");
    private static final Pattern US_SUFFIX = Pattern.compile("([A-Z]{1,5}) (?:PR ?([A-Z])|([ABU]))");

    @Override
    public boolean supportsDailyClose(String symbol) {
        if (symbol == null) return false;
        return KOREAN_CLOSE.matcher(symbol).matches() || US_SUFFIX.matcher(symbol).matches()
                || symbol.matches("[A-Z]{1,5}([.-][A-Z0-9]{1,3})?");
    }

    // 미국 시장의 우선주 · 클래스 · 유닛만 변환한다. 권리와 임시 종목을 모주로 합치지 않는다.
    private String closingTicker(String symbol) {
        Matcher suffix = US_SUFFIX.matcher(symbol);
        if (!suffix.matches()) return extractTicker(symbol);
        String code = suffix.group(2) != null ? "P" + suffix.group(2)
                : "U".equals(suffix.group(3)) ? "UN" : suffix.group(3);
        return suffix.group(1) + "-" + code;
    }

    private Optional<DailyClose> datedClose(String requested, String body, LocalDate day, ZoneId zone)
            throws java.io.IOException {
        JsonNode results = objectMapper.readTree(body).path("chart").path("result");
        if (!results.isArray() || results.size() != 1) return Optional.empty();
        JsonNode result = results.get(0);
        JsonNode meta = result.path("meta");
        String exchange = switch (meta.path("exchangeName").asText()) {
            case "KSC" -> "KOSPI";
            case "KOE" -> "KOSDAQ";
            case "NMS", "NGM", "NCM" -> "NASDAQ";
            case "NYQ" -> "NYSE";
            case "ASE" -> "AMEX";
            default -> "";
        };
        boolean korea = KOREAN_CLOSE.matcher(requested).matches();
        boolean correctMarket = korea
                ? (requested.endsWith(".KS") ? "KOSPI" : "KOSDAQ").equals(exchange)
                : Set.of("NYSE", "AMEX", "NASDAQ").contains(exchange);
        if (!correctMarket || !closingTicker(requested).equals(meta.path("symbol").asText())
                || !(korea ? "Asia/Seoul" : "America/New_York").equals(zone.getId())
                || !zone.getId().equals(meta.path("exchangeTimezoneName").asText())
                || !(korea ? "KRW" : "USD").equals(meta.path("currency").asText())
                || !"1d".equals(meta.path("dataGranularity").asText())
                || !Set.of("EQUITY", "ETF").contains(meta.path("instrumentType").asText())) {
            return Optional.empty();
        }

        JsonNode times = result.path("timestamp");
        JsonNode quote = result.path("indicators").path("quote").path(0);
        JsonNode prices = quote.path("close");
        JsonNode volumes = quote.path("volume");
        if (!times.isArray() || !prices.isArray() || !volumes.isArray()
                || prices.size() != times.size() || volumes.size() != times.size()) return Optional.empty();
        DailyClose close = null;
        for (int i = 0; i < times.size(); i++) {
            if (!times.get(i).isIntegralNumber() || !times.get(i).canConvertToLong()) return Optional.empty();
            LocalDate date = Instant.ofEpochSecond(times.get(i).longValue()).atZone(zone).toLocalDate();
            if (!date.equals(day)) continue;
            if (close != null || !prices.get(i).isNumber() || !volumes.get(i).isIntegralNumber()
                    || volumes.get(i).longValue() <= 0) return Optional.empty();
            BigDecimal value = prices.get(i).decimalValue();
            if (value.signum() <= 0) return Optional.empty();
            close = new DailyClose(day, value, exchange);
        }
        return Optional.ofNullable(close);
    }

    @Override
    public Map<String, DailyClose> getDailyCloses(List<String> symbols, LocalDate date, ZoneId marketZone) {
        long from = date.atStartOfDay(marketZone).toEpochSecond();
        long until = date.plusDays(1).atStartOfDay(marketZone).toEpochSecond();
        Map<String, DailyClose> closes = new HashMap<>();
        for (String symbol : symbols) {
            if (!supportsDailyClose(symbol)) {
                continue;
            }
            try {
                String url = UriComponentsBuilder.fromHttpUrl(API_URL + closingTicker(symbol))
                        .queryParam("period1", from).queryParam("period2", until)
                        .queryParam("interval", "1d").build().toUriString();
                ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
                datedClose(symbol, response.getBody(), date, marketZone)
                        .ifPresent(close -> closes.put(symbol, close));
            } catch (Exception e) {
                log.warn("Daily close unavailable");
            }
            // Preserve the existing request pace when collecting thousands of symbols.
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Daily close collection interrupted", e);
            }
        }
        return closes;
    }

    /**
     * 미국 종목의 일별 종가 이력 조회. backfill(과거 종가 소급 적재)이 소비한다.
     *
     * <p>동작: {@code API_URL + ticker + "?range=" + range + "&interval=1d"} 로 Yahoo chart 를
     * 호출해 {@code chart.result[0]} 의 {@code timestamp[]} × {@code indicators.quote[0].close[]} 를
     * 정규화한다. 각 봉의 일자 = {@code Instant.ofEpochSecond(ts).atZone(America/New_York).toLocalDate()}
     * (forward 좌표와 동일한 뉴욕 거래일 축). 종가가 null 인 거래일(거래정지·공휴일 등)은 0 으로
     * 채우지 않고 건너뛴다(조용한 0 금지).</p>
     *
     * <p>반환형은 {@link DailyHistory} — 단순 리스트가 아니라 rawPoints·nullSkipped 를 함께 실어
     * 요청 대비 부분결측을 호출 측 coverage 로 드러낸다. range null/blank → "1y".</p>
     *
     * @param symbol Provider 가 인식하는 심볼(미국은 ticker 직결)
     * @param range  Yahoo range 표기 (예: 1mo, 6mo, 1y, 5y). null/blank 이면 1y.
     * @return 거래일 오름차순 일별 종가 + 결측 카운트. 전부 결측이면 예외(빈 성공 금지).
     */
    // 실시간 갱신(yahooFinance)과 CB/Retry 인스턴스를 분리 — 백필 429 연쇄가
    // 스케줄러의 현재가 갱신 경로까지 여는(차단하는) 것을 막는다.
    @Retry(name = "yahooFinanceBackfill")
    @CircuitBreaker(name = "yahooFinanceBackfill")
    public DailyHistory getDailyHistory(String symbol, String range) {
        if (!supports(symbol)) {
            throw new IllegalArgumentException("Unsupported symbol: " + symbol);
        }

        String effectiveRange = (range == null || range.isBlank()) ? "1y" : range;
        try {
            String ticker = extractTicker(symbol);
            String url = API_URL + ticker + "?range=" + effectiveRange + "&interval=1d";

            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
            return parseDailyHistory(symbol, response.getBody(), effectiveRange, ZoneId.of("America/New_York"));
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Daily price history unavailable");
            throw new RuntimeException("Failed to get daily history for " + symbol, e);
        }
    }

    private DailyHistory parseDailyHistory(String symbol, String body, String effectiveRange, ZoneId marketZone)
            throws java.io.IOException {
        Map<String, Object> data = objectMapper.readValue(
            body,
            new TypeReference<Map<String, Object>>() {}
        );

        Map<String, Object> chart = (Map<String, Object>) data.get("chart");
        List<Map<String, Object>> results = (List<Map<String, Object>>) chart.get("result");

        if (results == null || results.isEmpty()) {
            throw new RuntimeException("No history data found for: " + symbol);
        }

        Map<String, Object> result = results.get(0);
        List<Number> timestamps = (List<Number>) result.get("timestamp");
        Map<String, Object> indicators = (Map<String, Object>) result.get("indicators");

        if (timestamps == null || indicators == null) {
            throw new RuntimeException("No timestamp/indicator data for: " + symbol);
        }

        List<Map<String, Object>> quotes = (List<Map<String, Object>>) indicators.get("quote");
        if (quotes == null || quotes.isEmpty()) {
            throw new RuntimeException("No quote series for: " + symbol);
        }
        List<Object> closes = (List<Object>) quotes.get(0).get("close");
        if (closes == null) {
            throw new RuntimeException("No close series for: " + symbol);
        }

        List<DailyClose> series = new ArrayList<>();
        int rawPoints = Math.min(timestamps.size(), closes.size());
        int nullSkipped = 0;
        for (int i = 0; i < rawPoints; i++) {
            Object closeObj = closes.get(i);
            if (closeObj == null) {
                // 거래정지/공휴일 등으로 종가가 비는 날 — 0 으로 채우지 않고 건너뛴다.
                nullSkipped++;
                continue;
            }
            LocalDate date = Instant.ofEpochSecond(timestamps.get(i).longValue())
                    .atZone(marketZone)
                    .toLocalDate();
            series.add(new DailyClose(date, new BigDecimal(closeObj.toString())));
        }

        if (series.isEmpty()) {
            throw new RuntimeException(
                    "History resolved to empty series for: " + symbol
                            + " (nullSkipped=" + nullSkipped + ")");
        }
        if (nullSkipped > 0) {
            log.warn("Incomplete history, skipping missing values");
        }
        return new DailyHistory(series, rawPoints, nullSkipped, effectiveRange);
    }

    /**
     * 현재가 + 직전 종가를 한 번에 조회한다. 시세 띠(변동률 표시)가 소비한다.
     *
     * <p>{@code supports} 를 거치지 않는다 — 지수(^KS11)·환율(KRW=X)처럼 종목 코드
     * 패턴에 맞지 않는 심볼을 다루기 때문이다. 호출 측이 심볼 목록을 통제한다는
     * 전제이며, 공개 경로에서는 설정에 등록된 심볼만 넘어온다.
     *
     * <p>{@code range=1d} 로 호출하면 {@code meta.chartPreviousClose} 가 직전 거래일
     * 종가가 된다. 값이 없으면 previousClose 를 null 로 두고 변동률을 포기한다.
     */
    @Retry(name = "yahooFinance")
    @CircuitBreaker(name = "yahooFinance")
    public MarketQuote getQuote(String symbol) {
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("symbol 이 비었습니다.");
        }
        String ticker = extractTicker(symbol);
        try {
            // ^KS11 의 '^' 는 URL 에서 그대로 쓸 수 없다. UriComponentsBuilder 로 인코딩한다.
            URI uri = UriComponentsBuilder.fromHttpUrl(API_URL + ticker)
                    .queryParam("range", "1d")
                    .queryParam("interval", "1d")
                    .build()
                    .encode()
                    .toUri();

            ResponseEntity<String> response = restTemplate.getForEntity(uri, String.class);
            Map<String, Object> data = objectMapper.readValue(
                response.getBody(),
                new TypeReference<Map<String, Object>>() {}
            );

            Map<String, Object> chart = (Map<String, Object>) data.get("chart");
            List<Map<String, Object>> results =
                    chart == null ? null : (List<Map<String, Object>>) chart.get("result");
            if (results == null || results.isEmpty()) {
                throw new RuntimeException("No quote data found for: " + symbol);
            }

            Map<String, Object> meta = (Map<String, Object>) results.get(0).get("meta");
            if (meta == null) {
                throw new RuntimeException("No quote meta for: " + symbol);
            }

            Object priceObj = meta.get("regularMarketPrice");
            if (priceObj == null) {
                throw new RuntimeException("No price in quote meta for: " + symbol);
            }
            Object prevObj = meta.get("previousClose");
            if (prevObj == null) {
                prevObj = meta.get("chartPreviousClose");
            }
            Object currencyObj = meta.get("currency");

            return new MarketQuote(
                    stripPrefix(symbol),
                    new BigDecimal(priceObj.toString()),
                    prevObj == null ? null : new BigDecimal(prevObj.toString()),
                    currencyObj == null ? null : currencyObj.toString());
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Quote unavailable");
            throw new RuntimeException("Failed to get quote for " + symbol, e);
        }
    }

    @Override
    public String getProviderName() {
        return "Yahoo Finance";
    }

    @Override
    public boolean isEnabled() {
        return true; // 무료 API이므로 항상 활성화
    }
    
    private String extractTicker(String symbol) {
        String ticker = stripPrefix(symbol);
        // 미국 클래스 A/B 보통주는 거래소의 점 표기와 Yahoo의 하이픈 표기가 다르다.
        // .KS/.KQ 등 거래소 접미사나 공백을 쓰는 우선주 표기는 변환하지 않는다.
        return ticker.matches("^[A-Z]{1,5}\\.[AB]$") ? ticker.replace('.', '-') : ticker;
    }

    private String stripPrefix(String symbol) {
        return symbol.startsWith(YAHOO_PREFIX) ? symbol.substring(YAHOO_PREFIX.length()) : symbol;
    }
}
