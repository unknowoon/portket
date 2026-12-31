package com.portket.integration;

import com.portket.app.domain.Portfolio;
import com.portket.app.domain.User;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.repository.UserRepository;
import com.portket.util.TestDataBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 애플리케이션 레이어의 read-then-throw (PortfolioService.validNameDup) 는 race 에서 새어나갈 수 있으므로
 * 본 통합 테스트는 service 를 우회하고 repository.saveAndFlush 직호출로 DB 제약 자체를 검증한다.
 *
 * 같은 이름이라도 user_id 가 다르면 허용되어야 하는 경계도 함께 단언.
 */
@SpringBootTest
@ActiveProfiles("test")
@DisplayName("포트폴리오 이름 유니크 제약 통합 테스트")
class PortfolioUniquenessIntegrationTest {

    @Autowired
    private PortfolioRepository portfolioRepository;
    @Autowired
    private UserRepository userRepository;

    @Test
    @DisplayName("같은 user_id 로 같은 이름 두 번 저장 시 두 번째가 DataIntegrityViolationException")
    void sameUserSameName_throwsDataIntegrityViolation() {
        User user = userRepository.saveAndFlush(TestDataBuilder.createUser());
        String name = "INV_D09_dup_" + System.nanoTime();

        Portfolio first = Portfolio.builder().user(user).name(name).build();
        portfolioRepository.saveAndFlush(first);

        Portfolio duplicate = Portfolio.builder().user(user).name(name).build();

        try {
            assertThatThrownBy(() -> portfolioRepository.saveAndFlush(duplicate))
                    .as("uq_portfolio_user_name UNIQUE 제약이 누락됨 — race 갭 그대로 남음")
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            portfolioRepository.delete(first);
            portfolioRepository.flush();
            userRepository.delete(user);
            userRepository.flush();
        }
    }

    @Test
    @DisplayName("다른 user_id 면 같은 이름이라도 허용된다 (제약 범위 경계)")
    void differentUserSameName_isAllowed() {
        User userA = userRepository.saveAndFlush(TestDataBuilder.createUser());
        User userB = userRepository.saveAndFlush(TestDataBuilder.createUser());
        String name = "INV_D09_cross_user_" + System.nanoTime();

        Portfolio pA = Portfolio.builder().user(userA).name(name).build();
        Portfolio pB = Portfolio.builder().user(userB).name(name).build();

        try {
            portfolioRepository.saveAndFlush(pA);
            assertThatCode(() -> portfolioRepository.saveAndFlush(pB))
                    .as("UNIQUE 제약 범위가 (user_id, name) 가 아니라 (name) 단독으로 잘못 좁혀짐")
                    .doesNotThrowAnyException();
        } finally {
            portfolioRepository.delete(pA);
            portfolioRepository.delete(pB);
            portfolioRepository.flush();
            userRepository.delete(userA);
            userRepository.delete(userB);
            userRepository.flush();
        }
    }
}
