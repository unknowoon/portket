package com.portket.config;

import com.github.benmanes.caffeine.cache.Policy;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.core.env.Environment;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.InterceptingClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;

import javax.sql.DataSource;
import java.lang.reflect.Field;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("런타임 설정 정책 회귀 잠금")
class ConfigurationPolicyTest {

    @Autowired private CacheManager cacheManager;
    @Autowired private DataSource dataSource;
    @Autowired private RestTemplate restTemplate;
    @Autowired private Environment environment;

    @Test
    @DisplayName("Caffeine 캐시 TTL 24h / maxSize 10_000")
    void caffeine_ttl24h_max10000() {
        // 동적 캐시는 첫 호출 시 생성되므로 한 번 흭득해 정책 introspection
        CaffeineCache cache = (CaffeineCache) cacheManager.getCache("policy-probe");
        assertThat(cache).as("Caffeine cache 생성").isNotNull();

        com.github.benmanes.caffeine.cache.Cache<Object, Object> nativeCache = cache.getNativeCache();

        Policy.Eviction<Object, Object> eviction = nativeCache.policy().eviction().orElseThrow(
                () -> new AssertionError("eviction policy 미설정 — maximumSize 손실"));
        assertThat(eviction.getMaximum()).isEqualTo(10_000L);

        Policy.FixedExpiration<Object, Object> exp = nativeCache.policy().expireAfterWrite().orElseThrow(
                () -> new AssertionError("expireAfterWrite 미설정 — TTL 정책 손실 (expireAfterAccess로 잘못 변경됐을 수 있음)"));
        assertThat(exp.getExpiresAfter()).isEqualTo(Duration.ofHours(24));
    }

    @Test
    @DisplayName("Hikari connection-timeout 5초 (풀 포화 시 fast-fail)")
    void hikari_connectionTimeout5s() {
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
        HikariDataSource ds = (HikariDataSource) dataSource;
        assertThat(ds.getConnectionTimeout())
                .as("application.yml#spring.datasource.hikari.connection-timeout 단위 또는 키 회귀 의심")
                .isEqualTo(5_000L);
    }

    @Test
    @DisplayName("RestTemplate connect 10s / read 30s (외부 API hang 방지)")
    void restTemplate_timeoutsApplied() throws Exception {
        // RestTemplateConfig 가 User-Agent interceptor 를 추가하므로 factory 가
        // InterceptingClientHttpRequestFactory 로 감싸져 있음 → 내부 SimpleClientHttpRequestFactory 추출
        ClientHttpRequestFactory raw = restTemplate.getRequestFactory();
        SimpleClientHttpRequestFactory factory;
        if (raw instanceof InterceptingClientHttpRequestFactory wrapper) {
            Field inner = InterceptingClientHttpRequestFactory.class.getSuperclass()
                    .getDeclaredField("requestFactory");
            inner.setAccessible(true);
            factory = (SimpleClientHttpRequestFactory) inner.get(wrapper);
        } else {
            factory = (SimpleClientHttpRequestFactory) raw;
        }

        int connectTimeout = readIntField(factory, "connectTimeout");
        int readTimeout = readIntField(factory, "readTimeout");

        assertThat(connectTimeout)
                .as("RestTemplateConfig connect timeout 회귀")
                .isEqualTo((int) Duration.ofSeconds(10).toMillis());
        assertThat(readTimeout)
                .as("RestTemplateConfig read timeout 회귀")
                .isEqualTo((int) Duration.ofSeconds(30).toMillis());
    }

    @Test
    @DisplayName("Profile group 결합 정책: dev 는 oauth-dev, prod 는 전용 oauth-prod 결합")
    void profileGroup_oauthBundled() {
        // 활성 프로필을 바꾸지 않고 group property 자체의 존재만 검증한다.
        // (group 정의가 깨지면 기동 시 OAuth 미로드 → 모든 로그인 실패)
        //
        String devGroup = environment.getProperty("spring.profiles.group.dev");
        String prodGroup = environment.getProperty("spring.profiles.group.prod");

        assertThat(devGroup)
                .as("dev profile group 정의 누락 — application.yml#spring.profiles.group.dev 확인")
                .isNotNull()
                .contains("oauth-dev");
        assertThat(prodGroup)
                .as("prod 는 전용 OAuth 설정(oauth-prod)을 결합해야 한다 — 개발 클라이언트 공용으로 되돌아가면 실패")
                .isNotNull()
                .contains("oauth-prod");
    }

    private static int readIntField(Object target, String fieldName) throws Exception {
        Field f = target.getClass().getDeclaredField(fieldName);
        f.setAccessible(true);
        return f.getInt(target);
    }
}
