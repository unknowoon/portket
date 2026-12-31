package com.portket.app.service.provider;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Upbit API를 통한 암호화폐 시세 Provider
 * 공개 API 사용 (API 키 불필요)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UpbitPriceProvider implements PriceProvider {

    private static final String UPBIT_PREFIX = "UPBIT:";
    private static final String API_URL = "https://api.upbit.com/v1/ticker";
    
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Override
    public boolean supports(String symbol) {
        return symbol != null && symbol.startsWith(UPBIT_PREFIX);
    }

    @Override
    @Retry(name = "upbit")
    @CircuitBreaker(name = "upbit")
    public BigDecimal getPrice(String symbol) {
        if (!supports(symbol)) {
            throw new IllegalArgumentException("Unsupported symbol: " + symbol);
        }

        try {
            String market = extractMarket(symbol);
            String url = API_URL + "?markets=" + market;
            
            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
            List<Map<String, Object>> tickers = objectMapper.readValue(
                response.getBody(), 
                new TypeReference<List<Map<String, Object>>>() {}
            );
            
            if (!tickers.isEmpty()) {
                Object priceObj = tickers.get(0).get("trade_price");
                return new BigDecimal(priceObj.toString());
            }
            
            throw new RuntimeException("No price data found for: " + symbol);
        } catch (Exception e) {
            log.error("Price unavailable");
            throw new RuntimeException("Failed to get price for " + symbol, e);
        }
    }

    @Override
    @Retry(name = "upbit")
    @CircuitBreaker(name = "upbit")
    public Map<String, BigDecimal> getPrices(List<String> symbols) {
        List<String> supportedSymbols = symbols.stream()
            .filter(this::supports)
            .collect(Collectors.toList());

        if (supportedSymbols.isEmpty()) {
            return new HashMap<>();
        }

        try {
            String markets = supportedSymbols.stream()
                .map(this::extractMarket)
                .collect(Collectors.joining(","));
            
            String url = API_URL + "?markets=" + markets;
            
            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
            List<Map<String, Object>> tickers = objectMapper.readValue(
                response.getBody(), 
                new TypeReference<List<Map<String, Object>>>() {}
            );
            
            Map<String, BigDecimal> prices = new HashMap<>();
            for (Map<String, Object> ticker : tickers) {
                String market = ticker.get("market").toString();
                Object priceObj = ticker.get("trade_price");
                String symbol = UPBIT_PREFIX + market;
                prices.put(symbol, new BigDecimal(priceObj.toString()));
            }
            
            return prices;
        } catch (Exception e) {
            log.error("Price unavailable");
            throw new RuntimeException("Failed to get prices", e);
        }
    }

    @Override
    public String getProviderName() {
        return "Upbit";
    }

    @Override
    public boolean isEnabled() {
        return true; // 공개 API이므로 항상 활성화
    }
    
    private String extractMarket(String symbol) {
        return symbol.replace(UPBIT_PREFIX, "");
    }
}