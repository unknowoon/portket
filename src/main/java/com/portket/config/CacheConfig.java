package com.portket.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
@EnableCaching
public class CacheConfig {

    /** 랜딩 시세 띠 캐시 이름. 기본 TTL(24h)과 달리 분 단위로 만료된다. */
    public static final String PUBLIC_QUOTES_CACHE = "publicQuotes";

    @Bean
    public CacheManager cacheManager(PublicQuoteProperties publicQuoteProperties) {
        CaffeineCacheManager manager = new CaffeineCacheManager();
        // recordStats() 활성화로 Spring Boot CacheMetricsAutoConfiguration이
        // cache.gets/cache.puts/cache.evictions 메트릭을 자동 바인딩한다.
        manager.setCaffeine(Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofHours(24))
                .recordStats());

        // 공개 시세는 인증 없이 호출된다. 기본 24시간 TTL 을 그대로 쓰면 하루 내내
        // 같은 값이 나가고, 캐시를 안 두면 외부 API 호출을 누구나 유발할 수 있다.
        // 짧은 TTL 하나로 두 문제를 같이 막는다.
        long ttlSeconds = publicQuoteProperties.ttlSeconds() > 0
                ? publicQuoteProperties.ttlSeconds()
                : 300L;
        manager.registerCustomCache(PUBLIC_QUOTES_CACHE, Caffeine.newBuilder()
                .maximumSize(64)
                .expireAfterWrite(Duration.ofSeconds(ttlSeconds))
                .recordStats()
                .build());

        return manager;
    }
}
