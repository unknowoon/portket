package com.portket.app.service.provider;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** ExchangeRate-API에서 환율을 조회한다. 호출 전 제공자의 이용 조건을 확인한다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExchangeRatePriceProvider implements PriceProvider {

    private static final String EXCHANGE_PREFIX = "EXCHANGE:";
    private static final String API_URL = "https://api.exchangerate-api.com/v4/latest/";
    
    @Value("${price.provider.exchange-rate.enabled:true}")
    private boolean enabled;
    
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final RetryRegistry retryRegistry;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    @Override
    public boolean supports(String symbol) {
        // EXCHANGE: 접두사 또는 통화쌍 패턴 (예: USDKRW, EXCHANGE:USD/KRW)
        if (symbol != null && symbol.startsWith(EXCHANGE_PREFIX)) {
            return true;
        }
        // 통화쌍 패턴 지원 (예: USDKRW, USD/KRW)
        return symbol != null && symbol.matches("^[A-Z]{3}[A-Z]{3}$|^[A-Z]{3}/[A-Z]{3}$");
    }

    @Override
    @io.github.resilience4j.retry.annotation.Retry(name = "exchangeRate")
    @io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker(name = "exchangeRate")
    public BigDecimal getPrice(String symbol) {
        if (!supports(symbol)) {
            throw new IllegalArgumentException("Unsupported symbol: " + symbol);
        }

        if (!enabled) {
            throw new RuntimeException("Exchange rate provider is disabled");
        }
        
        try {
            String[] currencies = extractCurrencies(symbol);
            String baseCurrency = currencies[0];
            String targetCurrency = currencies[1];
            
            String url = API_URL + baseCurrency;
            
            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
            Map<String, Object> data = objectMapper.readValue(
                response.getBody(), 
                new TypeReference<Map<String, Object>>() {}
            );
            
            Map<String, Object> rates = (Map<String, Object>) data.get("rates");
            Object rateObj = rates.get(targetCurrency);
            
            if (rateObj != null) {
                return new BigDecimal(rateObj.toString());
            }
            
            throw new RuntimeException("No exchange rate found for: " + symbol);
        } catch (Exception e) {
            log.error("Exchange rate unavailable");
            throw new RuntimeException("Failed to get exchange rate for " + symbol, e);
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
        
        if (!enabled) {
            log.warn("Exchange rate provider is disabled");
            return new HashMap<>();
        }
        
        Map<String, BigDecimal> prices = new HashMap<>();
        Map<String, List<String>> baseCurrencyMap = new HashMap<>();
        
        // 기준 통화별로 그룹화
        for (String symbol : supportedSymbols) {
            String[] currencies = extractCurrencies(symbol);
            String baseCurrency = currencies[0];
            
            baseCurrencyMap.computeIfAbsent(baseCurrency, k -> new ArrayList<>())
                .add(symbol);
        }
        
        // 기준 통화별로 일괄 조회. 개별 base의 일시 장애는 @Retry로 재시도하되,
        // 영구 실패는 조용히 스킵해 부분 결과를 반환한다 (다른 base 영향 최소화).
        Retry retry = retryRegistry.retry("exchangeRate");
        CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker("exchangeRate");

        for (Map.Entry<String, List<String>> entry : baseCurrencyMap.entrySet()) {
            String baseCurrency = entry.getKey();
            List<String> symbolsForBase = entry.getValue();

            Supplier<Map<String, Object>> decoratedFetch = Retry.decorateSupplier(
                retry,
                CircuitBreaker.decorateSupplier(circuitBreaker, () -> fetchRatesForBase(baseCurrency))
            );

            try {
                Map<String, Object> rates = decoratedFetch.get();

                for (String symbol : symbolsForBase) {
                    String[] currencies = extractCurrencies(symbol);
                    String targetCurrency = currencies[1];

                    Object rateObj = rates.get(targetCurrency);
                    if (rateObj != null) {
                        prices.put(symbol, new BigDecimal(rateObj.toString()));
                    }
                }

                Thread.sleep(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.warn("Exchange rate unavailable");
            }
        }
        
        return prices;
    }

    @Override
    public String getProviderName() {
        return "ExchangeRate API";
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }
    
    private String[] extractCurrencies(String symbol) {
        String cleanSymbol = symbol.replace(EXCHANGE_PREFIX, "");

        if (cleanSymbol.contains("/")) {
            return cleanSymbol.split("/");
        } else if (cleanSymbol.length() == 6) {
            return new String[]{cleanSymbol.substring(0, 3), cleanSymbol.substring(3)};
        } else {
            throw new IllegalArgumentException("Invalid currency pair format: " + symbol);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchRatesForBase(String baseCurrency) {
        try {
            String url = API_URL + baseCurrency;
            ResponseEntity<String> response = restTemplate.getForEntity(url, String.class);
            Map<String, Object> data = objectMapper.readValue(
                response.getBody(),
                new TypeReference<Map<String, Object>>() {}
            );
            return (Map<String, Object>) data.get("rates");
        } catch (Exception e) {
            throw new RuntimeException("Failed to fetch exchange rates for base " + baseCurrency, e);
        }
    }
}