package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.Currency;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.Portfolio;
import com.portket.app.domain.Transaction;
import com.portket.app.domain.User;
import com.portket.app.dto.TransactionInput;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.TransactionRepository;
import com.portket.app.repository.UserRepository;
import com.portket.security.jwt.JwtUtil;
import com.portket.util.TestDataBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@DisplayName("거래 조회 API의 포트폴리오 소속·사용자 범위")
class TransactionPortfolioScopeIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private UserRepository userRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private TransactionRepository transactionRepository;
    @Autowired private EntityManager entityManager;

    private User user;
    private Instrument instrument;
    private Cookie authentication;

    @BeforeEach
    void setUp() {
        user = userRepository.saveAndFlush(TestDataBuilder.createUser());
        String ticker = "TXP" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        instrument = instrumentRepository.saveAndFlush(Instrument.builder()
                .ticker(ticker).name("Workflow " + ticker).country("KR").market("KOSPI")
                .currency(Currency.KRW).assetClass(AssetClass.STOCK).currentPrice(new BigDecimal("100")).build());
        authentication = new Cookie("access_token", jwtUtil.generateAccessToken(user.getEmail()));
    }

    @Test
    @DisplayName("같은 종목을 두 포트폴리오에서 매수하면 list/recent 모두 거래에 저장한 소속을 반환")
    void listAndRecent_KeepEachTransactionsPortfolio_AndDoNotInferLegacyMembership() throws Exception {
        Portfolio first = portfolioRepository.saveAndFlush(TestDataBuilder.createPortfolio(user));
        Portfolio second = portfolioRepository.saveAndFlush(TestDataBuilder.createPortfolio(user));
        buy(first, "2");
        buy(second, "3");
        // 소속을 모르는 과거 거래는 현재 보유가 있다는 이유로 어느 포트폴리오에도 연결하지 않는다.
        Transaction legacy = transactionRepository.saveAndFlush(transaction(user, null, "1"));
        flushAndClear();

        for (String endpoint : List.of("/api/transactions", "/api/transactions/recent")) {
            JsonNode response = response(endpoint);
            assertThat(response.path("totalElements").asInt()).isEqualTo(3);
            JsonNode rows = response.path("data");
            assertThat(rows.size()).isEqualTo(3);
            assertThat(byQuantity(rows, "2").path("portfolioName").asText()).isEqualTo(first.getName());
            assertThat(byQuantity(rows, "3").path("portfolioName").asText()).isEqualTo(second.getName());
            JsonNode legacyRow = byQuantity(rows, "1");
            assertThat(legacyRow.path("id").asLong()).isEqualTo(legacy.getId());
            assertThat(legacyRow.path("portfolioName").isNull()).isTrue();
        }
    }

    @Test
    @DisplayName("타인 거래와 타인 포트폴리오 이름은 거래 목록과 최근 목록에 노출하지 않는다")
    void listAndRecent_KeepUserScope_OnTransactionsAndPortfolioJoin() throws Exception {
        User other = userRepository.saveAndFlush(TestDataBuilder.createUser());
        Portfolio privatePortfolio = portfolioRepository.saveAndFlush(TestDataBuilder.createPortfolio(other));
        transactionRepository.saveAndFlush(transaction(other, privatePortfolio, "5"));
        // 과거 데이터의 소유자 불일치까지 방어한다. 거래 자체는 본인 것이어도 타인의 이름은 노출하지 않는다.
        Transaction mismatched = transactionRepository.saveAndFlush(transaction(user, privatePortfolio, "4"));
        flushAndClear();

        for (String endpoint : List.of("/api/transactions", "/api/transactions/recent")) {
            JsonNode response = response(endpoint);
            assertThat(response.path("totalElements").asInt()).isEqualTo(1);
            assertThat(response.path("data").size()).isEqualTo(1);
            JsonNode row = response.path("data").get(0);
            assertThat(row.path("id").asLong()).isEqualTo(mismatched.getId());
            assertThat(row.path("portfolioName").isNull()).isTrue();
        }
    }

    private void buy(Portfolio portfolio, String quantity) throws Exception {
        BigDecimal qty = new BigDecimal(quantity);
        TransactionInput input = TransactionInput.builder().portfolioName(portfolio.getName())
                .ticker(instrument.getTicker()).transactionType(TransactionType.BUY).quantity(qty)
                .amount(qty.multiply(new BigDecimal("100"))).transactionDate(LocalDate.now()).build();
        mockMvc.perform(post("/api/transactions").cookie(authentication)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(input)))
                .andExpect(status().isCreated());
    }

    private Transaction transaction(User owner, Portfolio portfolio, String quantity) {
        BigDecimal qty = new BigDecimal(quantity);
        return Transaction.builder().user(owner).portfolio(portfolio).instrument(instrument)
                .transactionType(TransactionType.BUY).quantity(qty).amount(qty.multiply(new BigDecimal("100")))
                .transactionDate(LocalDate.now()).build();
    }

    private JsonNode response(String endpoint) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get(endpoint).cookie(authentication))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private static JsonNode byQuantity(JsonNode rows, String quantity) {
        BigDecimal expected = new BigDecimal(quantity);
        return StreamSupport.stream(rows.spliterator(), false)
                .filter(row -> row.path("quantity").decimalValue().compareTo(expected) == 0)
                .findFirst().orElseThrow();
    }
}
