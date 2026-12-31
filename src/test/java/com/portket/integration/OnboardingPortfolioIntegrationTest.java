package com.portket.integration;

import com.portket.app.domain.User;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 신규 사용자의 실제 JWT 인증·HTTP·DB 경로를 연결하며 테스트 데이터는 모두 롤백한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@DisplayName("신규 사용자 첫 포트폴리오 생성 통합 테스트")
class OnboardingPortfolioIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private UserRepository userRepository;
    @Autowired private EntityManager entityManager;

    private Cookie authentication;

    @BeforeEach
    void setUp() {
        User user = userRepository.saveAndFlush(TestDataBuilder.createUser());
        authentication = new Cookie("access_token", jwtUtil.generateAccessToken(user.getEmail()));
    }

    @Test
    @DisplayName("태그 없는 신규 사용자가 빈 포트폴리오와 별도 자산군 목표를 저장하고 온보딩을 완료한다")
    void newUserCompletesOnboardingWithoutInventedTags() throws Exception {
        assertThat(json(request(get("/api/tags"), null).andExpect(status().isOk())).path("data").size())
                .isZero();
        JsonNode recommendation = json(request(get("/api/goal/recommendation?riskScore=3"), null)
                .andExpect(status().isOk()));
        assertThat(recommendation.path("targetAllocation").path("STOCK").decimalValue())
                .isEqualByComparingTo("0.55");

        String name = "첫 포트폴리오";
        request(post("/api/portfolios"), Map.of("name", name, "components", List.of()))
                .andExpect(status().isCreated());
        request(patch("/api/portfolios/{name}/meta", name),
                Map.of("emoji", "🪙", "color", "var(--cat-1)", "riskScore", 3))
                .andExpect(status().isNoContent());
        request(post("/api/goal"), Map.of(
                "targetAllocation", recommendation.path("targetAllocation"),
                "horizonMonths", recommendation.path("horizonMonths").asInt()))
                .andExpect(status().isOk());
        request(put("/api/users/me/onboarding/complete"), null).andExpect(status().isOk());
        entityManager.flush();
        entityManager.clear();

        JsonNode portfolio = json(request(get("/api/portfolios/{name}", name), null)
                .andExpect(status().isOk())).path("data");
        assertThat(portfolio.path("id").asLong()).isPositive();
        assertThat(portfolio.path("components").size()).isZero();
        assertThat(portfolio.path("riskScore").asInt()).isEqualTo(3);
        JsonNode goal = json(request(get("/api/goal"), null).andExpect(status().isOk()));
        assertThat(goal.path("targetAllocation")).isEqualTo(recommendation.path("targetAllocation"));
        JsonNode me = json(request(get("/api/users/me"), null).andExpect(status().isOk()));
        assertThat(me.path("portfolioCount").asInt()).isEqualTo(1);
        assertThat(me.path("onboardedAt").isTextual()).isTrue();
        assertThat(json(request(get("/api/tags"), null).andExpect(status().isOk())).path("data").size())
                .isZero();

        request(post("/api/portfolios"), Map.of("name", name, "components", List.of()))
                .andExpect(status().isBadRequest());
        assertThat(json(request(get("/api/portfolios"), null).andExpect(status().isOk())).path("data").size())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("신규 생성도 null 구성과 합계가 틀린 비어 있지 않은 구성은 거절한다")
    void creationStillValidatesProvidedComponents() throws Exception {
        request(post("/api/portfolios"), Map.of("name", "구성 누락"))
                .andExpect(status().isBadRequest());
        JsonNode error = json(request(post("/api/portfolios"), Map.of(
                "name", "잘못된 비중", "components", List.of(Map.of(
                        "name", "STOCK", "componentType", "TAG", "weight", 99))))
                .andExpect(status().isBadRequest()));
        assertThat(error.path("message").asText()).contains("Total weight must be 100");
        assertThat(json(request(get("/api/portfolios"), null).andExpect(status().isOk())).path("data").size())
                .isZero();
    }

    @Test
    @DisplayName("이름·ID 기반 비중 변경은 기존 합계 100 검증을 유지한다")
    void updatesStillRejectEmptyTargets() throws Exception {
        Map<String, Object> input = Map.of("name", "목표 설정 전", "components", List.of());
        request(post("/api/portfolios"), input).andExpect(status().isCreated());
        long id = json(request(get("/api/portfolios/{name}", input.get("name")), null)
                .andExpect(status().isOk())).path("data").path("id").asLong();
        request(put("/api/portfolios"), input).andExpect(status().isBadRequest());
        request(put("/api/portfolios/by-id/{id}", id), input).andExpect(status().isBadRequest());
    }

    private ResultActions request(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.cookie(authentication);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(body));
        }
        return mockMvc.perform(request);
    }

    private JsonNode json(ResultActions response) throws Exception {
        return objectMapper.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }
}
