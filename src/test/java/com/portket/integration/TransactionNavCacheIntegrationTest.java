package com.portket.integration;

import com.portket.app.constant.Benchmark;
import com.portket.app.constant.NavInterval;
import com.portket.app.constant.NavRange;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.User;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("거래 commit·rollback에 따른 실제 NAV 캐시 일관성")
class TransactionNavCacheIntegrationTest extends TransactionReplayHttpSupport {
    @Autowired private CacheManager cacheManager;

    @Test
    @DisplayName("HTTP 저장·삭제 직후 서로 다른 기간의 NAV가 새 원장을 반영한다")
    void committedCreateAndDeleteRefreshRealNavResponses() {
        seedPriceHistory();
        User other = newUser();
        assertThat(lastNav(user, "3M")).isEqualByComparingTo("0");
        assertThat(lastNav(user, "ALL")).isEqualByComparingTo("0");
        assertThat(lastNav(other, "3M")).isEqualByComparingTo("0");
        Object otherCached = cache().get(key(other, NavRange.THREE_M, Benchmark.NONE, NavInterval.DAILY)).get();

        buy(portfolio, "10", "1000", day);

        // KRW close 150 × 10 shares minus BUY cash flow 1000 = NAV 500.
        assertThat(lastNav(user, "3M")).isEqualByComparingTo("500");
        assertThat(lastNav(user, "ALL")).isEqualByComparingTo("500");
        assertThat(cache().get(key(other, NavRange.THREE_M, Benchmark.NONE, NavInterval.DAILY)).get())
                .isSameAs(otherCached);

        assertStatus(delete(latestId()), 204);

        assertThat(lastNav(user, "3M")).isEqualByComparingTo("0");
        assertThat(lastNav(user, "ALL")).isEqualByComparingTo("0");
        assertThat(cache().get(key(other, NavRange.THREE_M, Benchmark.NONE, NavInterval.DAILY)).get())
                .isSameAs(otherCached);
    }

    @Test
    @DisplayName("성공한 commit은 자기 사용자 NAV 45개 조합만 제거한다")
    void commitEvictsAllFortyFiveKeysOnlyForOwner() {
        User other = newUser();
        Object ownerValue = new Object();
        Object otherValue = new Object();
        putEveryVariant(user, ownerValue);
        putEveryVariant(other, otherValue);
        Cache unrelated = cacheManager.getCache("publicQuotes");
        String unrelatedKey = "replay-regression-" + user.getId();
        unrelated.put(unrelatedKey, otherValue);

        try {
            buy(portfolio, "10", "1000", day);

            assertEveryVariantAbsent(user);
            assertEveryVariantSame(other, otherValue);
            assertThat(unrelated.get(unrelatedKey).get()).isSameAs(otherValue);

            putEveryVariant(user, ownerValue);
            assertStatus(delete(latestId()), 204);

            assertEveryVariantAbsent(user);
            assertEveryVariantSame(other, otherValue);
            assertThat(unrelated.get(unrelatedKey).get()).isSameAs(otherValue);
        } finally {
            unrelated.evict(unrelatedKey);
            removeEveryVariant(other);
            removeEveryVariant(user);
        }
    }

    @Test
    @DisplayName("명시 사용자 저장도 외부 transaction commit까지 NAV 무효화를 미룬다")
    void invalidationWaitsForOuterTransactionCommit() {
        Object cached = new Object();
        putEveryVariant(user, cached);

        transactionTemplate().executeWithoutResult(status -> {
            transactionService.save(input(portfolio, TransactionType.BUY, "10", "1000", day), user);
            assertThat(transactionCount()).isEqualTo(1);
            assertEveryVariantSame(user, cached);
        });

        assertThat(transactionCount()).isEqualTo(1);
        assertEveryVariantAbsent(user);
    }

    @Test
    @DisplayName("외부 저장·삭제 rollback과 HTTP 거절은 기존 원장·snapshot·NAV 캐시를 보존한다")
    void rejectedMutationAndOuterRollbackPreserveCachedState() {
        buy(portfolio, "10", "1000", day);
        long originalId = latestId();
        Map<String, List<Map<String, Object>>> before = state(user);
        Object cached = new Object();
        putEveryVariant(user, cached);

        try {
            ResponseEntity<String> rejected = post(portfolio, TransactionType.SELL, "1", "100", day.minusDays(1));
            assertStatus(rejected, 400);
            assertThat(state(user)).isEqualTo(before);
            assertEveryVariantSame(user, cached);

            transactionTemplate().executeWithoutResult(status -> {
                transactionService.save(input(portfolio, TransactionType.BUY, "10", "2000", day.plusDays(1)), user);
                assertThat(transactionCount()).isEqualTo(2);
                assertEveryVariantSame(user, cached);
                status.setRollbackOnly();
            });
            assertThat(state(user)).isEqualTo(before);
            assertEveryVariantSame(user, cached);

            asUser(user, () -> transactionTemplate().executeWithoutResult(status -> {
                transactionService.delete(originalId);
                // JDBC does not trigger JPA's automatic flush. Exercise rollback after the
                // actual DELETE SQL, not merely after marking the entity for removal.
                transactionRepository.flush();
                assertThat(transactionCount()).isZero();
                assertEveryVariantSame(user, cached);
                status.setRollbackOnly();
            }));
            assertThat(state(user)).isEqualTo(before);
            assertEveryVariantSame(user, cached);
        } finally {
            removeEveryVariant(user);
        }
    }

    private void seedPriceHistory() {
        for (LocalDate date = day; !date.isAfter(LocalDate.now(clock)); date = date.plusDays(1)) {
            jdbc.update("insert into price_history(instrument_id, price_date, close, created_at, updated_at) "
                    + "values (?, ?, 150, now(), now())", instrument.getId(), date);
        }
    }

    private BigDecimal lastNav(User owner, String range) {
        ResponseEntity<String> response = request(owner, HttpMethod.GET,
                "/api/portfolio-summary/nav-series?range=" + range + "&benchmark=NONE&interval=DAILY", null);
        assertStatus(response, 200);
        JsonNode points = json(response).path("points");
        assertThat(points.isArray()).isTrue();
        assertThat(points.size()).isPositive();
        return points.get(points.size() - 1).path("value").decimalValue();
    }

    private Cache cache() {
        Cache found = cacheManager.getCache("navSeries");
        assertThat(found).isNotNull();
        return found;
    }

    private String key(User owner, NavRange range, Benchmark benchmark, NavInterval interval) {
        return owner.getId() + "|ALL|" + range.name() + "|" + benchmark.name() + "|" + interval.name();
    }

    private List<String> keys(User owner) {
        List<String> keys = new java.util.ArrayList<>();
        for (NavRange range : NavRange.values()) {
            for (Benchmark benchmark : Benchmark.values()) {
                for (NavInterval interval : NavInterval.values()) keys.add(key(owner, range, benchmark, interval));
            }
        }
        assertThat(keys).hasSize(45);
        return keys;
    }

    private void putEveryVariant(User owner, Object value) {
        keys(owner).forEach(key -> cache().put(key, value));
    }

    private void assertEveryVariantAbsent(User owner) {
        keys(owner).forEach(key -> assertThat(cache().get(key)).as("Evicted NAV key %s", key).isNull());
    }

    private void assertEveryVariantSame(User owner, Object expected) {
        keys(owner).forEach(key -> {
            Cache.ValueWrapper value = cache().get(key);
            assertThat(value).as("Preserved NAV key %s", key).isNotNull();
            assertThat(value.get()).as("Unchanged NAV value %s", key).isSameAs(expected);
        });
    }

    private void removeEveryVariant(User owner) {
        keys(owner).forEach(key -> cache().evict(key));
    }
}
