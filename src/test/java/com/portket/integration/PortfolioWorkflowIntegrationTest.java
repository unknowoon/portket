package com.portket.integration;

import com.portket.app.constant.AssetClass;
import com.portket.app.constant.ComponentType;
import com.portket.app.constant.Currency;
import com.portket.app.constant.TransactionType;
import com.portket.app.domain.Instrument;
import com.portket.app.domain.User;
import com.portket.app.dto.GoalInput;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.TransactionInput;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.UserRepository;
import com.portket.security.jwt.JwtUtil;
import com.portket.util.TestDataBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 실제 JWT 필터·컨트롤러·서비스·저장소를 연결한다. 모든 fixture와 요청의 변경은 롤백한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@DisplayName("포트폴리오 점검 사용자 흐름 API 통합 테스트")
class PortfolioWorkflowIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private UserRepository userRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private EntityManager entityManager;

    private Cookie authentication;

    @Test
    @DisplayName("목표 설정 → 거래 기록 → 종목 편차 진단 → 거래 삭제 후 유지 → 가격 결측 시 판단 보류")
    void portfolioReview_UsesStoredTargetsAndTrades_AndKeepsMissingDataDistinctFromHold() throws Exception {
        User user = userRepository.saveAndFlush(TestDataBuilder.createUser());
        String suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Instrument first = instrumentRepository.saveAndFlush(instrument("WFA" + suffix));
        Instrument second = instrumentRepository.saveAndFlush(instrument("WFB" + suffix));
        authentication = new Cookie("access_token", jwtUtil.generateAccessToken(user.getEmail()));
        String portfolioName = "workflow-" + suffix;

        // 생성과 목표 변경을 모두 HTTP 계약으로 통과시킨다. 이 테스트는 공유 환율 행을 수정하지 않는다.
        request(post("/api/portfolios"), portfolio(portfolioName, component(first, "100")))
                .andExpect(status().isCreated());
        flushAndClear();
        JsonNode created = json(request(get("/api/portfolios/{name}", portfolioName), null)
                .andExpect(status().isOk())).path("data");
        long portfolioId = created.path("id").asLong();
        assertThat(portfolioId).isPositive();

        request(put("/api/portfolios/by-id/{id}", portfolioId),
                portfolio(portfolioName, component(first, "50"), component(second, "50")))
                .andExpect(status().isOk());
        request(post("/api/goal"), GoalInput.builder()
                .targetAllocation(Map.of(AssetClass.STOCK, BigDecimal.ONE)).horizonMonths(24).build())
                .andExpect(status().isOk());
        flushAndClear();
        JsonNode savedTargets = json(request(get("/api/portfolios/by-id/{id}", portfolioId), null)
                .andExpect(status().isOk())).path("data").path("components");
        assertThat(savedTargets.size()).isEqualTo(2);
        savedTargets.forEach(target -> assertThat(target.path("weight").decimalValue()).isEqualByComparingTo("50"));

        JsonNode empty = diagnose(portfolioId);
        assertThat(empty.path("overallAction").asText()).isEqualTo("DATA_UNAVAILABLE");
        assertThat(empty.path("tradePlanAvailable").asBoolean()).isFalse();

        buy(portfolioName, first, "10");
        buy(portfolioName, second, "10");
        buy(portfolioName, first, "80");
        flushAndClear();
        JsonNode holdings = holdings(portfolioName);
        assertThat(holdings.path("valuationComplete").asBoolean()).isTrue();
        assertThat(holdings.path("totalAmountKrw").decimalValue()).isEqualByComparingTo("10000");
        assertThat(byTicker(holdings.path("data"), first.getTicker()).path("quantity").decimalValue())
                .isEqualByComparingTo("90");
        assertThat(byTicker(holdings.path("data"), second.getTicker()).path("quantity").decimalValue())
                .isEqualByComparingTo("10");

        // 전체 주식 100% 목표를 달성했어도 개별 종목 50/50 목표의 이탈은 놓치지 않는다.
        JsonNode overallGoal = json(request(get("/api/goals/current/allocation"), null)
                .andExpect(status().isOk()));
        assertThat(overallGoal.path("overallAction").asText()).isEqualTo("HOLD");
        JsonNode transactions = transactions();
        assertThat(transactions.size()).isEqualTo(3);
        long addedBuyId = StreamSupport.stream(transactions.spliterator(), false)
                .filter(tx -> tx.path("ticker").asText().equals(first.getTicker()))
                .filter(tx -> tx.path("quantity").decimalValue().compareTo(new BigDecimal("80")) == 0)
                .findFirst().orElseThrow().path("id").asLong();

        JsonNode rebalance = diagnose(portfolioId);
        long proposalId = rebalance.path("id").asLong();
        assertThat(rebalance.path("overallAction").asText()).isEqualTo("REBALANCE");
        assertThat(rebalance.path("tradePlanAvailable").asBoolean()).isTrue();
        assertThat(rebalance.path("breaches").isEmpty()).isTrue();
        assertThat(rebalance.path("assetClassItems").get(0).path("breached").asBoolean()).isFalse();
        JsonNode sell = byTicker(rebalance.path("items"), first.getTicker());
        JsonNode purchase = byTicker(rebalance.path("items"), second.getTicker());
        assertThat(sell.path("action").asText()).isEqualTo("SELL");
        assertThat(purchase.path("action").asText()).isEqualTo("BUY");
        assertThat(sell.path("requiredQuantity").decimalValue()).isEqualByComparingTo("40");
        assertThat(purchase.path("requiredQuantity").decimalValue()).isEqualByComparingTo("40");
        assertThat(purchase.path("requiredValue").decimalValue())
                .isLessThanOrEqualTo(sell.path("requiredValue").decimalValue());
        assertThat(rebalance.path("totalCost").decimalValue()).isEqualByComparingTo("4000");
        flushAndClear();
        JsonNode stored = json(request(get("/api/rebalance-proposals/{id}", proposalId), null)
                .andExpect(status().isOk()));
        assertThat(stored.path("componentItems")).isEqualTo(rebalance.path("componentItems"));
        assertThat(stored.path("items")).isEqualTo(rebalance.path("items"));
        assertThat(transactions().size()).as("진단·추천 저장은 실거래를 만들지 않는다").isEqualTo(3);

        request(delete("/api/transactions/{id}", addedBuyId), null).andExpect(status().isNoContent());
        flushAndClear();
        assertThat(transactions().size()).isEqualTo(2);
        JsonNode restored = holdings(portfolioName);
        assertThat(restored.path("totalAmountKrw").decimalValue()).isEqualByComparingTo("2000");
        restored.path("data").forEach(holding -> {
            assertThat(holding.path("quantity").decimalValue()).isEqualByComparingTo("10");
            assertThat(holding.path("weight").decimalValue()).isEqualByComparingTo("50");
        });
        JsonNode hold = diagnose(portfolioId);
        assertThat(hold.path("overallAction").asText()).isEqualTo("HOLD");
        assertThat(hold.path("tradePlanAvailable").asBoolean()).isTrue();
        assertThat(hold.path("totalCost").decimalValue()).isZero();
        hold.path("items").forEach(item -> {
            assertThat(item.path("action").asText()).isEqualTo("HOLD");
            assertThat(item.path("requiredQuantity").decimalValue()).isZero();
        });
        JsonNode earlier = json(request(get("/api/rebalance-proposals/{id}", proposalId), null)
                .andExpect(status().isOk()));
        assertThat(earlier.path("overallAction").asText()).isEqualTo("REBALANCE");
        assertThat(earlier.path("totalInvestmentAmount").decimalValue()).isEqualByComparingTo("10000");

        // 외부 공급자를 호출하지 않고 테스트 전용 종목의 가격 결측만 재현한다.
        Instrument missingPrice = instrumentRepository.findById(second.getId()).orElseThrow();
        missingPrice.updateCurrentPrice(null);
        instrumentRepository.saveAndFlush(missingPrice);
        entityManager.clear();
        JsonNode unavailable = diagnose(portfolioId);
        assertThat(unavailable.path("overallAction").asText()).isEqualTo("DATA_UNAVAILABLE");
        assertThat(unavailable.path("tradePlanAvailable").asBoolean()).isFalse();
        assertThat(unavailable.path("unpricedInstruments").get(0).path("ticker").asText()).isEqualTo(second.getTicker());
        unavailable.path("componentItems").forEach(component ->
                assertThat(component.path("currentWeight").isNull()).isTrue());
        unavailable.path("items").forEach(item ->
                assertThat(item.path("requiredQuantity").decimalValue()).isZero());
        JsonNode unavailableGoal = json(request(get("/api/goals/current/allocation"), null)
                .andExpect(status().isOk()));
        assertThat(unavailableGoal.path("overallAction").asText()).isEqualTo("DATA_UNAVAILABLE");
        assertThat(unavailableGoal.path("valuationComplete").asBoolean()).isFalse();
        assertThat(unavailableGoal.path("totalValue").isNull()).isTrue();
        assertThat(unavailableGoal.path("missingData").get(0).path("reason").asText()).isEqualTo("NO_PRICE");
    }

    private ResultActions request(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.cookie(authentication);
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(body));
        return mockMvc.perform(request);
    }

    private JsonNode json(ResultActions response) throws Exception {
        return objectMapper.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private JsonNode diagnose(long portfolioId) throws Exception {
        return json(request(post("/api/portfolios/{id}/rebalance-proposals", portfolioId), null)
                .andExpect(status().isCreated()));
    }

    private JsonNode holdings(String portfolioName) throws Exception {
        return json(request(get("/api/holdings/{name}", portfolioName), null)
                .andExpect(status().isOk())).path("data");
    }

    private JsonNode transactions() throws Exception {
        return json(request(get("/api/transactions"), null).andExpect(status().isOk())).path("data");
    }

    private void buy(String portfolioName, Instrument instrument, String quantity) throws Exception {
        BigDecimal qty = new BigDecimal(quantity);
        request(post("/api/transactions"), TransactionInput.builder()
                .portfolioName(portfolioName).ticker(instrument.getTicker()).transactionType(TransactionType.BUY)
                .quantity(qty).amount(qty.multiply(new BigDecimal("100"))).transactionDate(LocalDate.now()).build())
                .andExpect(status().isCreated());
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private static PortfolioInput portfolio(String name, PortfolioComponentRequest... components) {
        return PortfolioInput.builder().name(name).components(List.of(components)).build();
    }

    private static PortfolioComponentRequest component(Instrument instrument, String weight) {
        return PortfolioComponentRequest.builder().name(instrument.getTicker())
                .componentType(ComponentType.INSTRUMENT).weight(new BigDecimal(weight)).build();
    }

    private static Instrument instrument(String ticker) {
        return Instrument.builder().ticker(ticker).name("Workflow " + ticker).market("KOSPI").country("KR")
                .currency(Currency.KRW).assetClass(AssetClass.STOCK).currentPrice(new BigDecimal("100")).build();
    }

    private static JsonNode byTicker(JsonNode items, String ticker) {
        return StreamSupport.stream(items.spliterator(), false)
                .filter(item -> item.path("ticker").asText().equals(ticker))
                .findFirst().orElseThrow();
    }
}
