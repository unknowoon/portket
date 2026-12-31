package com.portket.integration;

import com.portket.app.constant.ComponentType;
import com.portket.app.constant.PortfolioRiskProfile;
import com.portket.app.domain.*;
import com.portket.app.dto.PortfolioComponentRequest;
import com.portket.app.dto.PortfolioInput;
import com.portket.app.dto.PortfolioMemberOutput;
import com.portket.app.dto.PortfolioMetaInput;
import com.portket.app.dto.PortfolioOutput;
import com.portket.app.dto.http.DataResponse;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.repository.*;
import com.portket.app.service.PortfolioService;
import com.portket.util.TestDataBuilder;
import com.portket.util.TestHelper;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("포트폴리오 통합 테스트")
class PortfolioIntegrationTest {

    @Autowired private PortfolioService portfolioService;
    @Autowired private UserRepository userRepository;
    @Autowired private PortfolioRepository portfolioRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private HoldingRepository holdingRepository;
    @Autowired private TagRepository tagRepository;

    private User testUser;
    private Instrument appleStock;
    private Instrument googleStock;

    @BeforeEach
    void setUp() {
        testUser = userRepository.save(TestDataBuilder.createUser());
        appleStock = TestHelper.findOrCreateInstrument(instrumentRepository, "AAPL", "Apple Inc.", new BigDecimal("150.00"));
        googleStock = TestHelper.findOrCreateInstrument(instrumentRepository, "GOOGL", "Google Inc.", new BigDecimal("2000.00"));
    }

    @Test
    @DisplayName("포트폴리오 생성 - 종목 구성")
    void createPortfolio_WithInstruments() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioInput input = PortfolioInput.builder()
                    .name("My Portfolio")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("60")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("40")).build()
                    ))
                    .build();

            portfolioService.createPortfolio(input);

            Portfolio saved = portfolioRepository.findByUserAndName(testUser, "My Portfolio").orElseThrow();
            assertThat(saved.getPortfolioInstruments()).hasSize(2);
        }
    }

    @Test
    @DisplayName("포트폴리오 생성 - 비중합 != 100 시 예외")
    void createPortfolio_InvalidWeight_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioInput input = PortfolioInput.builder()
                    .name("Bad Portfolio")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("60")).build()
                    ))
                    .build();

            assertThatThrownBy(() -> portfolioService.createPortfolio(input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("100");
        }
    }

    @Test
    @DisplayName("포트폴리오 중복 이름 생성 시 예외")
    void createPortfolio_DuplicateName_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioInput input = PortfolioInput.builder()
                    .name("My Portfolio")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build();

            portfolioService.createPortfolio(input);

            assertThatThrownBy(() -> portfolioService.createPortfolio(input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Already exist");
        }
    }

    @Test
    @DisplayName("포트폴리오 삭제")
    void deletePortfolio() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            PortfolioInput input = PortfolioInput.builder()
                    .name("To Delete")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build();

            portfolioService.createPortfolio(input);
            assertThat(portfolioRepository.findByUserAndName(testUser, "To Delete")).isPresent();

            portfolioService.deletePortfolio("To Delete");
            assertThat(portfolioRepository.findByUserAndName(testUser, "To Delete")).isEmpty();
        }
    }

    @Test
    @DisplayName("비중 변경 성공 - 50/50 → 60/40")
    void updateWeight_ChangeWeight() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 초기 50/50 포트폴리오 생성
            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Weight Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build()
                    ))
                    .build());

            // 60/40으로 비중 변경
            portfolioService.updateWeight(PortfolioInput.builder()
                    .name("Weight Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("60")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("40")).build()
                    ))
                    .build());

            // 조회하여 검증
            DataResponse<PortfolioOutput> response = portfolioService.get("Weight Test");
            assertThat(response.getData().getComponents()).hasSize(2);
            assertThat(response.getData().getComponents())
                    .extracting("weight")
                    .containsExactlyInAnyOrder(new BigDecimal("60"), new BigDecimal("40"));
        }
    }

    @Test
    @DisplayName("구성 변경 성공 - 2종목 → 1종목으로 변경")
    void updateWeight_ReduceComponents() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 초기 AAPL + GOOGL 포트폴리오 생성
            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Reduce Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build()
                    ))
                    .build());

            // AAPL만 100%로 변경
            portfolioService.updateWeight(PortfolioInput.builder()
                    .name("Reduce Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            // 조회하여 검증 — 1종목만 남아야 함
            DataResponse<PortfolioOutput> response = portfolioService.get("Reduce Test");
            assertThat(response.getData().getComponents()).hasSize(1);
            assertThat(response.getData().getComponents().get(0).getWeight()).isEqualByComparingTo(new BigDecimal("100"));
        }
    }

    @Test
    @DisplayName("구성 추가 - 2종목 → 3종목으로 변경")
    void updateWeight_AddComponent() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            Instrument msftStock = TestHelper.findOrCreateInstrument(instrumentRepository, "MSFT", "Microsoft Corp.", new BigDecimal("300.00"));

            // 초기 AAPL + GOOGL
            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Add Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build()
                    ))
                    .build());

            // AAPL + GOOGL + MSFT 3종목으로 변경
            portfolioService.updateWeight(PortfolioInput.builder()
                    .name("Add Test")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("40")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("30")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(msftStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("30")).build()
                    ))
                    .build());

            // 조회하여 검증 — 3종목
            DataResponse<PortfolioOutput> response = portfolioService.get("Add Test");
            assertThat(response.getData().getComponents()).hasSize(3);
        }
    }

    @Test
    @DisplayName("존재하지 않는 포트폴리오 삭제 시 예외")
    void deletePortfolio_NotExist_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            assertThatThrownBy(() -> portfolioService.deletePortfolio("NonExistent"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Not exist");
        }
    }

    @Test
    @DisplayName("시각 메타 갱신 — get/list 응답에 emoji/color/riskProfile/riskScore 모두 노출")
    void updateMeta_AndExposedInGetAndList() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Meta Target")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            portfolioService.updateMeta("Meta Target", PortfolioMetaInput.builder()
                    .emoji("🍅")
                    .color("oklch(0.7 0.1 30)")
                    .riskProfile(PortfolioRiskProfile.GROWTH)
                    .riskScore(70)
                    .build());

            // 단건 조회 — 4개 필드 모두 노출
            DataResponse<PortfolioOutput> single = portfolioService.get("Meta Target");
            assertThat(single.getData().getEmoji()).isEqualTo("🍅");
            assertThat(single.getData().getColor()).isEqualTo("oklch(0.7 0.1 30)");
            assertThat(single.getData().getRiskProfile()).isEqualTo(PortfolioRiskProfile.GROWTH);
            assertThat(single.getData().getRiskScore()).isEqualTo(70);

            // 목록 조회 — 동일하게 노출 (PortfolioFinder.listPortfoliosWithName 의 메타 보강 검증)
            ListResponse<PortfolioOutput> list = portfolioService.listPortfolio("Meta Target");
            assertThat(list.getData()).hasSize(1);
            PortfolioOutput inList = list.getData().get(0);
            assertThat(inList.getEmoji()).isEqualTo("🍅");
            assertThat(inList.getColor()).isEqualTo("oklch(0.7 0.1 30)");
            assertThat(inList.getRiskProfile()).isEqualTo(PortfolioRiskProfile.GROWTH);
            assertThat(inList.getRiskScore()).isEqualTo(70);
        }
    }

    @Test
    @DisplayName("시각 메타 부분 갱신 — emoji 만 보내도 나머지 필드는 보존")
    void updateMeta_PartialUpdate_PreservesOthers() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Partial")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            // 1차: 4개 모두 설정
            portfolioService.updateMeta("Partial", PortfolioMetaInput.builder()
                    .emoji("📈").color("blue")
                    .riskProfile(PortfolioRiskProfile.AGGRESSIVE).riskScore(90)
                    .build());

            // 2차: emoji 만 변경
            portfolioService.updateMeta("Partial", PortfolioMetaInput.builder()
                    .emoji("🚀")
                    .build());

            DataResponse<PortfolioOutput> response = portfolioService.get("Partial");
            assertThat(response.getData().getEmoji()).isEqualTo("🚀");
            assertThat(response.getData().getColor()).isEqualTo("blue");
            assertThat(response.getData().getRiskProfile()).isEqualTo(PortfolioRiskProfile.AGGRESSIVE);
            assertThat(response.getData().getRiskScore()).isEqualTo(90);
        }
    }

    @Test
    @DisplayName("시각 메타 미설정 포트폴리오 — 모든 필드 null 노출 (생성 직후)")
    void createdPortfolio_HasNullMetaByDefault() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Plain")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            DataResponse<PortfolioOutput> response = portfolioService.get("Plain");
            assertThat(response.getData().getEmoji()).isNull();
            assertThat(response.getData().getColor()).isNull();
            assertThat(response.getData().getRiskProfile()).isNull();
            assertThat(response.getData().getRiskScore()).isNull();
        }
    }

    @Test
    @DisplayName("id 기반 단건 조회 — 이름 변경 후에도 동일 id 로 접근")
    void getById_ResolvesAfterRename() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Old Name")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            Portfolio created = portfolioRepository.findByUserAndName(testUser, "Old Name").orElseThrow();
            Long id = created.getId();

            // id 기반으로 이름 변경
            portfolioService.updateById(id, PortfolioInput.builder()
                    .name("New Name")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            // id 로 조회 시 새 이름 노출
            DataResponse<PortfolioOutput> response = portfolioService.getById(id);
            assertThat(response.isInqYn()).isTrue();
            assertThat(response.getData().getName()).isEqualTo("New Name");
        }
    }

    @Test
    @DisplayName("id 기반 갱신 실패 — 다른 포트폴리오와 이름 충돌 시 거부")
    void updateById_NameCollision_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Existing")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Renaming")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            Long renamingId = portfolioRepository.findByUserAndName(testUser, "Renaming")
                    .orElseThrow().getId();

            assertThatThrownBy(() -> portfolioService.updateById(renamingId, PortfolioInput.builder()
                    .name("Existing")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(googleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Already exist");
        }
    }

    @Test
    @DisplayName("멤버 통합 뷰 — 태그 + 종목이 한 리스트로 평탄화되어 반환")
    void getMembers_ReturnsFlatList() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 종목 + 태그 혼합 구성
            tagRepository.save(com.portket.app.domain.Tag.builder()
                    .name("기술주").user(testUser)
                    .instrumentTags(new java.util.ArrayList<>())
                    .build());

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Mixed")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("60")).build(),
                            PortfolioComponentRequest.builder()
                                    .name("기술주").componentType(ComponentType.TAG)
                                    .weight(new BigDecimal("40")).build()
                    ))
                    .build());

            ListResponse<PortfolioMemberOutput> members = portfolioService.getMembers("Mixed");
            assertThat(members.getTotalElements()).isEqualTo(2);
            assertThat(members.getData()).extracting("kind")
                    .containsExactlyInAnyOrder(ComponentType.TAG, ComponentType.INSTRUMENT);
            assertThat(members.getData()).extracting("ref")
                    .containsExactlyInAnyOrder("기술주", appleStock.getTicker());
        }
    }

    @Test
    @DisplayName("같은 종목을 두 번 추가 — 두 행으로 저장되고 weight 합산 가능")
    void duplicateInstrument_AllowedAndWeightsSum() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // AAPL 두 번 추가 — 각 50%, 합 100%
            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("Dup AAPL")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build(),
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("50")).build()
                    ))
                    .build());

            Portfolio saved = portfolioRepository.findByUserAndName(testUser, "Dup AAPL").orElseThrow();
            // 두 row 로 저장됨 (UNIQUE 제약 제거 효과)
            assertThat(saved.getPortfolioInstruments()).hasSize(2);
            BigDecimal total = saved.getPortfolioInstruments().stream()
                    .map(PortfolioInstrument::getWeight)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(total).isEqualByComparingTo("100");
        }
    }

    @Test
    @DisplayName("포트폴리오 조회")
    void getPortfolio() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            portfolioService.createPortfolio(PortfolioInput.builder()
                    .name("View Me")
                    .components(List.of(
                            PortfolioComponentRequest.builder()
                                    .name(appleStock.getTicker()).componentType(ComponentType.INSTRUMENT)
                                    .weight(new BigDecimal("100")).build()
                    ))
                    .build());

            DataResponse<PortfolioOutput> response = portfolioService.get("View Me");
            assertThat(response.isInqYn()).isTrue();
            assertThat(response.getData().getName()).isEqualTo("View Me");
            assertThat(response.getData().getComponents()).hasSize(1);
        }
    }
}
