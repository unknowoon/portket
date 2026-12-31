package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.AuthProvider;
import com.portket.app.constant.Currency;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Balance;
import com.portket.app.domain.Holding;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.Transaction;
import com.portket.app.domain.User;
import com.portket.app.dto.TransactionInput;
import com.portket.app.repository.BalanceRepository;
import com.portket.app.repository.HoldingRepository;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.app.repository.UserRepository;
import com.portket.app.service.TransactionService;
import com.portket.security.CustomUserDetails;
import com.portket.security.jwt.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("거래 원장 재계산의 실제 HTTP·PostgreSQL 회귀")
class TransactionReplayIntegrationTest extends TransactionReplayHttpSupport {

    @Test
    @DisplayName("늦게 기록한 중간 날짜 매수는 거래일 순서로 15주·평균 150을 만든다")
    void backdatedBuyReplaysChronologically() {
        buy(portfolio, "10", "1000", day);
        sell(portfolio, "5", "600", day.plusDays(2));

        buy(portfolio, "10", "2000", day.plusDays(1));

        assertHolding(portfolio, "15", "150");
        assertBalance(user, "15", "150");
        assertThat(jdbc.queryForList("select transaction_date from transactions where user_id = ? "
                        + "order by transaction_date, id", LocalDate.class, user.getId()))
                .containsExactly(day, day.plusDays(1), day.plusDays(2));
        JsonNode recent = json(request(user, HttpMethod.GET, "/api/transactions/recent?limit=5", null));
        assertThat(recent.path("data").size()).isEqualTo(3);
        assertThat(recent.path("data").get(0).path("portfolioName").asText()).isEqualTo(portfolio.getName());
    }

    @Test
    @DisplayName("현재 잔고가 충분해도 최초 매수 이전 매도는 원장과 비중까지 모두 보존한다")
    void historicalOversellRollsBackEveryWrite() {
        buy(portfolio, "10", "1000", day.plusDays(2));
        Map<String, List<Map<String, Object>>> before = state(user);

        ResponseEntity<String> rejected = post(portfolio, TransactionType.SELL, "1", "100", day);

        assertStatus(rejected, 400);
        assertThat(json(rejected).path("message").asText())
                .contains(day.toString(), instrument.getTicker(), "수량", "1");
        assertThat(state(user)).isEqualTo(before);
    }

    @Test
    @DisplayName("동일 날짜는 기록 id 순서이며 새 매수를 기존 매도 앞에 끼우지 않는다")
    void sameDayUsesAscendingId() {
        buy(portfolio, "10", "1000", day);
        sell(portfolio, "5", "600", day);
        buy(portfolio, "10", "2000", day);

        assertHolding(portfolio, "15", "166.67");
        assertBalance(user, "15", "166.67");
        List<Long> ids = jdbc.queryForList("select id from transactions where user_id = ? order by id desc",
                Long.class, user.getId());
        JsonNode rows = json(request(user, HttpMethod.GET, "/api/transactions?page=1&size=10", null)).path("data");
        assertThat(rows.size()).isEqualTo(3);
        assertThat(rows.get(0).path("id").asLong()).isEqualTo(ids.get(0));
        assertThat(rows.get(2).path("id").asLong()).isEqualTo(ids.get(2));
    }

    @Test
    @DisplayName("삭제는 대상 포트폴리오만 바꾸고 전체 잔고는 모든 소속 원장으로 계산한다")
    void deletePreservesOtherPortfolioAndReplaysBalance() {
        Portfolio other = newPortfolio(user);
        buy(portfolio, "10", "1000", day);
        long removedId = latestId();
        buy(other, "10", "3000", day.plusDays(1));
        buy(portfolio, "5", "1000", day.plusDays(2));
        List<Map<String, Object>> untouched = holdingRows(other);

        assertStatus(delete(removedId), 204);

        assertHolding(portfolio, "5", "200");
        assertHolding(other, "10", "300");
        assertBalance(user, "15", "266.67");
        assertThat(holdingRows(other)).isEqualTo(untouched);
        assertThat(transactionCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("후속 매도를 불가능하게 만드는 매수 삭제는 모든 기존 값을 보존한다")
    void unsafeDeleteChangesNothing() {
        buy(portfolio, "10", "1000", day);
        long buyId = latestId();
        sell(portfolio, "5", "600", day.plusDays(1));
        Map<String, List<Map<String, Object>>> before = state(user);

        ResponseEntity<String> rejected = delete(buyId);

        assertStatus(rejected, 400);
        assertThat(json(rejected).path("message").asText())
                .contains(day.plusDays(1).toString(), instrument.getTicker(), "수량");
        assertThat(state(user)).isEqualTo(before);
    }

    enum UnsafeHistory {
        NULL_PORTFOLIO, FOREIGN_PORTFOLIO, MANUAL_BALANCE, MANUAL_HOLDING,
        ZERO_BALANCE, ZERO_HOLDING, MISMATCHED_BALANCE, MISMATCHED_HOLDING
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(UnsafeHistory.class)
    @DisplayName("소속 불명 원장과 설명할 수 없는 기존 snapshot은 저장·삭제 모두 거절한다")
    void legacyGuardsPreserveExistingState(UnsafeHistory kind) {
        Long existingId = null;
        switch (kind) {
            case NULL_PORTFOLIO -> existingId = rawTransaction(null, "10", "1000", TransactionType.BUY, day).getId();
            case FOREIGN_PORTFOLIO -> existingId = rawTransaction(newPortfolio(newUser()),
                    "10", "1000", TransactionType.BUY, day).getId();
            case MANUAL_BALANCE -> rawBalance("10", "100");
            case MANUAL_HOLDING -> rawHolding("10", "100");
            default -> {
                buy(portfolio, "10", "1000", day);
                existingId = latestId();
                String table = kind == UnsafeHistory.ZERO_BALANCE || kind == UnsafeHistory.MISMATCHED_BALANCE
                        ? "balances" : "holdings";
                String quantity = kind == UnsafeHistory.ZERO_BALANCE || kind == UnsafeHistory.ZERO_HOLDING ? "0" : "5";
                // Only the fixture's known row is changed; table names are closed enum choices.
                jdbc.update("update " + table + " set quantity = ? where instrument_id = ?",
                        decimal(quantity), instrument.getId());
            }
        }
        Map<String, List<Map<String, Object>>> before = state(user);

        ResponseEntity<String> created = post(portfolio, TransactionType.BUY, "1", "100", day.plusDays(1));

        assertStatus(created, 400);
        assertThat(json(created).path("message").asText()).isNotBlank();
        assertThat(state(user)).isEqualTo(before);
        if (existingId != null) {
            assertStatus(delete(existingId), 400);
            assertThat(state(user)).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("빈 원장과 수량 0인 기존 snapshot은 첫 거래를 허용한다")
    void zeroSnapshotWithEmptyLedgerIsAllowed() {
        rawHolding("0", "999");
        rawBalance("0", "999");

        buy(portfolio, "2", "200", day);

        assertHolding(portfolio, "2", "100");
        assertBalance(user, "2", "100");
    }

    @Test
    @DisplayName("snapshot 자체가 없으면 유효한 기존 원장으로 보유와 잔고를 복구한다")
    void missingSnapshotsCanBeRebuiltFromLedger() {
        buy(portfolio, "10", "1000", day);
        jdbc.update("delete from holdings where portfolio_id = ?", portfolio.getId());
        jdbc.update("delete from balances where user_id = ?", user.getId());

        buy(portfolio, "10", "2000", day.plusDays(1));

        assertHolding(portfolio, "20", "150");
        assertBalance(user, "20", "150");
    }

    @Test
    @DisplayName("Balance 두 자리와 Holding 네 자리 수량 차이는 허용하고 잘못된 평균은 복구한다")
    void guardHandlesDecimalQuantityAndAverageMismatch() {
        buy(portfolio, "0.0123", "1.23", day);
        jdbc.update("update holdings set average_price = 999 where portfolio_id = ?", portfolio.getId());
        jdbc.update("update balances set average_price = 999 where user_id = ?", user.getId());

        buy(portfolio, "0.0123", "2.46", day.plusDays(1));

        assertHolding(portfolio, "0.0246", "150");
        assertBalance(user, "0.02", "150");
    }

    @Test
    @DisplayName("초과 소수 입력도 DB에 저장된 수량 네 자리·총액 두 자리로 즉시 계산한다")
    void replayUsesPersistedLedgerPrecision() {
        buy(portfolio, "1.00005", "1.005", day);

        Map<String, Object> first = jdbc.queryForMap("select quantity, amount from transactions where id = ?", latestId());
        assertThat((BigDecimal) first.get("quantity")).isEqualByComparingTo("1.0001");
        assertThat((BigDecimal) first.get("amount")).isEqualByComparingTo("1.01");
        assertHolding(portfolio, "1.0001", "1.01");
        assertBalance(user, "1.00", "1.01");

        buy(portfolio, "1", "3", day.plusDays(1));

        assertHolding(portfolio, "2.0001", "2.00");
        assertBalance(user, "2.00", "2.00");
    }

    @Test
    @DisplayName("기존 과거 매도 오류를 복구하는 앞선 매수는 순수량 guard로 막지 않는다")
    void repairingAnInvalidHistoricalPrefixIsAllowed() {
        rawTransaction(portfolio, "5", "500", TransactionType.SELL, day.plusDays(1));
        rawTransaction(portfolio, "10", "1000", TransactionType.BUY, day.plusDays(2));
        rawHolding("5", "100");
        rawBalance("5", "100");

        buy(portfolio, "5", "1000", day);

        assertHolding(portfolio, "10", "100");
        assertBalance(user, "10", "100");
    }

    @Test
    @DisplayName("외부 REQUIRED 트랜잭션이 롤백되면 추가 거래와 snapshot 변경도 남지 않는다")
    void outerTransactionRollbackRestoresLedgerAndSnapshots() {
        buy(portfolio, "10", "1000", day);
        Map<String, List<Map<String, Object>>> before = state(user);

        transactionTemplate().executeWithoutResult(status -> {
            transactionService.save(input(portfolio, TransactionType.BUY, "10", "2000", day.plusDays(1)), user);
            assertThat(transactionCount()).isEqualTo(2);
            status.setRollbackOnly();
        });

        assertThat(state(user)).isEqualTo(before);
    }
}

/**
 * A real HTTP server and committed fixture rows, shared only by the three replay regressions.
 * There is deliberately no test-level @Transactional: a successful response must be committed,
 * and JDBC assertions must observe stored numeric precision, not a JPA first-level cache.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.scheduling.enabled=false", "price.scheduler.enabled=false", "public-quotes.enabled=false"
})
@ActiveProfiles("test")
abstract class TransactionReplayHttpSupport {
    @Autowired protected TestRestTemplate http;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JwtUtil jwtUtil;
    @Autowired protected UserRepository userRepository;
    @Autowired protected PortfolioRepository portfolioRepository;
    @Autowired protected InstrumentRepository instrumentRepository;
    @Autowired protected TransactionRepository transactionRepository;
    @Autowired protected HoldingRepository holdingRepository;
    @Autowired protected BalanceRepository balanceRepository;
    @Autowired protected TransactionService transactionService;
    @Autowired protected PlatformTransactionManager transactionManager;
    @Autowired protected Clock clock;

    protected User user;
    protected Portfolio portfolio;
    protected Instrument instrument;
    protected LocalDate day;
    private final List<Long> fixtureUserIds = new ArrayList<>();
    private final List<Long> fixtureInstrumentIds = new ArrayList<>();

    @BeforeEach
    void createCommittedFixture() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2_000);
        factory.setReadTimeout(15_000);
        http.getRestTemplate().setRequestFactory(factory);
        user = newUser();
        portfolio = newPortfolio(user);
        instrument = instrumentRepository.saveAndFlush(Instrument.builder()
                .ticker("R" + UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                .name("원장 HTTP 검증 종목").country("KR").market("KOSPI")
                .currency(Currency.KRW).assetClass(AssetClass.STOCK).currentPrice(decimal("150")).build());
        fixtureInstrumentIds.add(instrument.getId());
        day = LocalDate.now(clock).minusDays(12);
    }

    @AfterEach
    void deleteOnlyThisTestsCommittedFixtures() {
        SecurityContextHolder.clearContext();
        transactionTemplate().executeWithoutResult(status -> {
            for (Long id : fixtureUserIds) jdbc.update("delete from transactions where user_id = ?", id);
            for (Long id : fixtureUserIds) {
                jdbc.update("delete from holdings where portfolio_id in (select id from portfolios where user_id = ?)", id);
                jdbc.update("delete from balances where user_id = ?", id);
                jdbc.update("delete from portfolio_instruments where portfolio_id in (select id from portfolios where user_id = ?)", id);
                jdbc.update("delete from portfolios where user_id = ?", id);
                jdbc.update("delete from users where id = ?", id);
            }
            for (Long id : fixtureInstrumentIds) {
                jdbc.update("delete from price_history where instrument_id = ?", id);
                jdbc.update("delete from instruments where id = ?", id);
            }
        });
    }

    protected User newUser() {
        User created = userRepository.saveAndFlush(User.builder().email("replay-" + UUID.randomUUID() + "@example.test")
                .name("원장 검증 사용자").provider(AuthProvider.GOOGLE).build());
        fixtureUserIds.add(created.getId());
        return created;
    }

    protected Portfolio newPortfolio(User owner) {
        return portfolioRepository.saveAndFlush(Portfolio.builder().user(owner)
                .name("원장 검증 " + UUID.randomUUID().toString().substring(0, 8)).build());
    }

    protected TransactionInput input(Portfolio target, TransactionType type, String quantity, String amount, LocalDate date) {
        return TransactionInput.builder().portfolioName(target.getName()).ticker(instrument.getTicker())
                .transactionType(type).quantity(decimal(quantity)).amount(decimal(amount)).transactionDate(date).build();
    }

    protected ResponseEntity<String> request(User owner, HttpMethod method, String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.add(HttpHeaders.COOKIE, "access_token=" + jwtUtil.generateToken(owner.getEmail()));
        return http.exchange(path, method, new HttpEntity<>(body, headers), String.class);
    }

    protected ResponseEntity<String> post(Portfolio target, TransactionType type, String quantity, String amount, LocalDate date) {
        return request(user, HttpMethod.POST, "/api/transactions", input(target, type, quantity, amount, date));
    }

    protected void buy(Portfolio target, String quantity, String amount, LocalDate date) {
        assertStatus(post(target, TransactionType.BUY, quantity, amount, date), 201);
    }

    protected void sell(Portfolio target, String quantity, String amount, LocalDate date) {
        assertStatus(post(target, TransactionType.SELL, quantity, amount, date), 201);
    }

    protected ResponseEntity<String> delete(long id) {
        return request(user, HttpMethod.DELETE, "/api/transactions/" + id, null);
    }

    protected static void assertStatus(ResponseEntity<String> response, int expected) {
        assertThat(response.getStatusCode().value()).as("HTTP response body: %s", response.getBody()).isEqualTo(expected);
    }

    protected JsonNode json(ResponseEntity<String> response) {
        try {
            return objectMapper.readTree(response.getBody());
        } catch (Exception failure) {
            throw new AssertionError("Expected a JSON HTTP response", failure);
        }
    }

    protected long latestId() {
        return jdbc.queryForObject("select max(id) from transactions where user_id = ?", Long.class, user.getId());
    }

    protected long transactionCount() {
        return jdbc.queryForObject("select count(*) from transactions where user_id = ?", Long.class, user.getId());
    }

    protected List<Map<String, Object>> holdingRows(Portfolio target) {
        return jdbc.queryForList("select * from holdings where portfolio_id = ? order by id", target.getId());
    }

    protected Map<String, List<Map<String, Object>>> state(User owner) {
        return Map.of(
                "transactions", jdbc.queryForList("select * from transactions where user_id = ? order by id", owner.getId()),
                "balances", jdbc.queryForList("select * from balances where user_id = ? order by id", owner.getId()),
                "holdings", jdbc.queryForList("select * from holdings where portfolio_id in "
                        + "(select id from portfolios where user_id = ?) order by id", owner.getId()));
    }

    protected void assertHolding(Portfolio target, String quantity, String averagePrice) {
        Map<String, Object> row = jdbc.queryForMap("select quantity, average_price from holdings "
                + "where portfolio_id = ? and instrument_id = ?", target.getId(), instrument.getId());
        assertThat((BigDecimal) row.get("quantity")).isEqualByComparingTo(quantity);
        assertThat((BigDecimal) row.get("average_price")).isEqualByComparingTo(averagePrice);
    }

    protected void assertBalance(User owner, String quantity, String averagePrice) {
        Map<String, Object> row = jdbc.queryForMap("select quantity, average_price from balances "
                + "where user_id = ? and instrument_id = ?", owner.getId(), instrument.getId());
        assertThat((BigDecimal) row.get("quantity")).isEqualByComparingTo(quantity);
        assertThat((BigDecimal) row.get("average_price")).isEqualByComparingTo(averagePrice);
    }

    protected Transaction rawTransaction(Portfolio target, String quantity, String amount, TransactionType type, LocalDate date) {
        return transactionRepository.saveAndFlush(Transaction.builder().user(user).portfolio(target).instrument(instrument)
                .transactionType(type).quantity(decimal(quantity)).amount(decimal(amount)).transactionDate(date).build());
    }

    protected void rawHolding(String quantity, String averagePrice) {
        holdingRepository.saveAndFlush(Holding.builder().portfolio(portfolio).instrument(instrument)
                .quantity(decimal(quantity)).averagePrice(decimal(averagePrice)).weight(decimal("100")).build());
    }

    protected void rawBalance(String quantity, String averagePrice) {
        balanceRepository.saveAndFlush(Balance.builder().user(user).instrument(instrument)
                .quantity(decimal(quantity)).averagePrice(decimal(averagePrice)).build());
    }

    protected TransactionTemplate transactionTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    protected void asUser(User owner, Runnable action) {
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        CustomUserDetails principal = new CustomUserDetails(owner);
        context.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        try {
            action.run();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    protected static BigDecimal decimal(String value) {
        return new BigDecimal(value);
    }
}
