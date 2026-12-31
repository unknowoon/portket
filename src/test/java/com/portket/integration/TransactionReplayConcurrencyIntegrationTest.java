package com.portket.integration;

import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Portfolio;
import com.portket.app.dto.BalanceSaveInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

@Timeout(30)
@DisplayName("거래 쓰기의 실제 HTTP·PostgreSQL 사용자 단위 동시성")
class TransactionReplayConcurrencyIntegrationTest extends TransactionReplayHttpSupport {

    @Test
    @DisplayName("서로 다른 포트폴리오 첫 매수 두 건이 공유 Balance를 유실하지 않는다")
    void concurrentCreatesSerializeAcrossPortfolios() throws Exception {
        Portfolio other = newPortfolio(user);

        List<ResponseEntity<String>> responses = raceWhileUserIsLocked(
                () -> post(portfolio, TransactionType.BUY, "3", "300", day),
                () -> post(other, TransactionType.BUY, "7", "1400", day));

        responses.forEach(response -> assertStatus(response, 201));
        assertThat(transactionCount()).isEqualTo(2);
        assertHolding(portfolio, "3", "100");
        assertHolding(other, "7", "200");
        assertBalance(user, "10", "170");
        assertThat(jdbc.queryForObject("select count(*) from balances where user_id = ?", Long.class, user.getId()))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("기존 매수 삭제와 새 매수가 겹쳐도 최종 원장 한 건과 집계가 일치한다")
    void concurrentCreateAndDeleteAreAtomic() throws Exception {
        buy(portfolio, "10", "1000", day);
        long deletedId = latestId();

        List<ResponseEntity<String>> responses = raceWhileUserIsLocked(
                () -> post(portfolio, TransactionType.BUY, "5", "1000", day.plusDays(1)),
                () -> delete(deletedId));

        assertStatus(responses.get(0), 201);
        assertStatus(responses.get(1), 204);
        assertThat(transactionCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from transactions where id = ?", Long.class, deletedId))
                .isZero();
        assertHolding(portfolio, "5", "200");
        assertBalance(user, "5", "200");
    }

    @Test
    @DisplayName("동시에 각각 가능한 매도를 요청해도 합계가 보유량을 넘으면 한 건만 성공한다")
    void concurrentSellsCannotSpendTheSameQuantityTwice() throws Exception {
        buy(portfolio, "10", "1000", day);

        List<ResponseEntity<String>> responses = raceWhileUserIsLocked(
                () -> post(portfolio, TransactionType.SELL, "6", "600", day.plusDays(1)),
                () -> post(portfolio, TransactionType.SELL, "6", "600", day.plusDays(1)));

        assertThat(responses.stream().map(response -> response.getStatusCode().value()))
                .containsExactlyInAnyOrder(201, 400);
        assertThat(transactionCount()).isEqualTo(2);
        assertHolding(portfolio, "4", "100");
        assertBalance(user, "4", "100");
    }

    @Test
    @DisplayName("직접 잔고 생성도 거래와 같은 잠금에 참여해 임의 snapshot을 덮어쓰지 않는다")
    void directBalanceCreationParticipatesInUserSerialization() throws Exception {
        BalanceSaveInput manual = BalanceSaveInput.builder().ticker(instrument.getTicker())
                .transactionType(TransactionType.BUY).quantity(decimal("7")).averagePrice(decimal("100")).build();

        List<ResponseEntity<String>> responses = raceWhileUserIsLocked(
                () -> request(user, HttpMethod.POST, "/api/balances", manual),
                () -> post(portfolio, TransactionType.BUY, "3", "300", day));

        assertThat(responses.stream().map(response -> response.getStatusCode().value()))
                .containsExactlyInAnyOrder(201, 400);
        if (responses.get(0).getStatusCode().value() == 201) {
            assertThat(transactionCount()).isZero();
            assertThat(holdingRows(portfolio)).isEmpty();
            assertBalance(user, "7", "100");
        } else {
            assertThat(transactionCount()).isEqualTo(1);
            assertHolding(portfolio, "3", "100");
            assertBalance(user, "3", "100");
        }
    }

    /**
     * Hold the documented user coordination lock before sending both HTTP requests. Both
     * requests must reach a real PostgreSQL lock wait before release; a sleep-only race could
     * pass accidentally when the requests run sequentially. No service/repository is mocked.
     * The test uses three connections (the gate and two requests), matching the CI pool size.
     */
    private List<ResponseEntity<String>> raceWhileUserIsLocked(
            Callable<ResponseEntity<String>> first, Callable<ResponseEntity<String>> second) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new java.util.ArrayList<>();
        try {
            transactionTemplate().executeWithoutResult(status -> {
                jdbc.queryForObject("select id from users where id = ? for update", Long.class, user.getId());
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("HTTP start gate timed out");
                    return first.call();
                }));
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("HTTP start gate timed out");
                    return second.call();
                }));
                try {
                    assertThat(ready.await(5, TimeUnit.SECONDS)).as("Both HTTP workers are ready").isTrue();
                    start.countDown();
                    awaitTwoDatabaseLockWaits();
                    assertThat(futures).allMatch(future -> !future.isDone());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Interrupted while coordinating HTTP writes", interrupted);
                }
            });
            return List.of(futures.get(0).get(15, TimeUnit.SECONDS), futures.get(1).get(15, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            workers.shutdown();
            if (!workers.awaitTermination(16, TimeUnit.SECONDS)) workers.shutdownNow();
        }
    }

    private void awaitTwoDatabaseLockWaits() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        int waiting = 0;
        while (System.nanoTime() < deadline) {
            waiting = jdbc.queryForObject("select count(*) from pg_stat_activity where datname = current_database() "
                            + "and pid <> pg_backend_pid() and state = 'active' and wait_event_type = 'Lock'", Integer.class);
            if (waiting >= 2) return;
            // Clear PostgreSQL's transaction-local statistics snapshot before the next observation.
            jdbc.execute("select pg_stat_clear_snapshot()");
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(20));
        }
        assertThat(waiting).as("Both HTTP writes must wait for the existing user row lock").isGreaterThanOrEqualTo(2);
    }
}
