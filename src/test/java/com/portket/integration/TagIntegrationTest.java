package com.portket.integration;

import com.portket.app.domain.*;
import com.portket.app.dto.InstrumentOutput;
import com.portket.app.dto.TagInput;
import com.portket.app.dto.TagMetaInput;
import com.portket.app.dto.TagOutput;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.repository.*;
import com.portket.app.service.TagService;
import com.portket.app.repository.InstrumentTagRepository;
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

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DisplayName("태그 통합 테스트")
class TagIntegrationTest {

    @Autowired private TagService tagService;
    @Autowired private UserRepository userRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private TagRepository tagRepository;
    @Autowired private InstrumentTagRepository instrumentTagRepository;
    @Autowired private EntityManager entityManager;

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
    @DisplayName("태그 생성 + 종목 연결")
    void createTag_WithInstruments() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            TagInput input = TagInput.builder()
                    .name("Tech")
                    .instruments(List.of(appleStock.getTicker(), googleStock.getTicker()))
                    .build();

            tagService.createTag(input);

            Tag saved = tagRepository.findByUserAndName(testUser, "Tech").orElseThrow();
            assertThat(saved.getInstrumentTags()).hasSize(2);
        }
    }

    @Test
    @DisplayName("중복 태그 생성 시 예외")
    void createTag_Duplicate_ThrowsException() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(appleStock.getTicker())).build());

            assertThatThrownBy(() ->
                    tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(googleStock.getTicker())).build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("이미 등록된");
        }
    }

    @Test
    @DisplayName("태그 목록 조회")
    void listTags() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(appleStock.getTicker())).build());
            tagService.createTag(TagInput.builder().name("Growth").instruments(List.of(googleStock.getTicker())).build());

            ListResponse<TagOutput> response = tagService.list();
            assertThat(response.getData()).hasSize(2);
        }
    }

    @Test
    @DisplayName("태그별 종목 조회")
    void getTagInstruments() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(appleStock.getTicker(), googleStock.getTicker())).build());

            ListResponse<InstrumentOutput> response = tagService.get("Tech");
            assertThat(response.getData()).hasSize(2);
            assertThat(response.getData()).extracting(InstrumentOutput::getTicker)
                    .containsExactlyInAnyOrder(appleStock.getTicker(), googleStock.getTicker());
        }
    }

    @Test
    @DisplayName("태그에 종목 추가")
    void addInstrumentToTag() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(appleStock.getTicker())).build());
            tagService.addTag(googleStock.getTicker(), "Tech");

            // flush and clear to force re-read from DB
            entityManager.flush();
            entityManager.clear();

            Tag tag = tagRepository.findByUserAndName(testUser, "Tech").orElseThrow();
            assertThat(tag.getInstrumentTags()).hasSize(2);
        }
    }

    @Test
    @DisplayName("태그 전체 삭제")
    void deleteTag() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(appleStock.getTicker())).build());
            tagService.deleteTagAll(TagInput.builder().name("Tech").build());

            assertThat(tagRepository.findByUserAndName(testUser, "Tech")).isEmpty();
        }
    }

    @Test
    @DisplayName("다중 태그 종목에서 하나만 삭제 시 나머지 태그 매핑 유지")
    void deleteTag_MultipleTagsOnSameInstrument_OnlyTargetRemoved() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // 종목 AAPL을 "Tech"와 "Growth" 태그 모두에 추가
            tagService.createTag(TagInput.builder().name("Tech").instruments(List.of(appleStock.getTicker())).build());
            tagService.createTag(TagInput.builder().name("Growth").instruments(List.of(appleStock.getTicker())).build());

            entityManager.flush();
            entityManager.clear();

            // "Tech" 태그에서 AAPL 제거
            tagService.deleteTag(appleStock.getTicker(), "Tech");

            entityManager.flush();
            entityManager.clear();

            // "Tech" 태그에는 AAPL이 없어야 함
            Tag tech = tagRepository.findByUserAndName(testUser, "Tech").orElseThrow();
            assertThat(tech.getInstrumentTags()).isEmpty();

            // "Growth" 태그에는 AAPL이 여전히 있어야 함
            Tag growth = tagRepository.findByUserAndName(testUser, "Growth").orElseThrow();
            assertThat(growth.getInstrumentTags()).hasSize(1);
            assertThat(growth.getInstrumentTags().get(0).getInstrument().getTicker())
                    .isEqualTo(appleStock.getTicker());
        }
    }

    @Test
    @DisplayName("태그 시각 메타 갱신 — list 응답에 color/note 노출")
    void updateMeta_AndExposedInList() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder()
                    .name("Tech")
                    .instruments(List.of(appleStock.getTicker()))
                    .build());

            tagService.updateMeta("Tech", TagMetaInput.builder()
                    .color("oklch(0.7 0.15 200)")
                    .note("기술주 그룹")
                    .build());

            ListResponse<TagOutput> list = tagService.list();
            assertThat(list.getData()).hasSize(1);
            TagOutput tag = list.getData().get(0);
            assertThat(tag.getName()).isEqualTo("Tech");
            assertThat(tag.getColor()).isEqualTo("oklch(0.7 0.15 200)");
            assertThat(tag.getNote()).isEqualTo("기술주 그룹");
        }
    }

    @Test
    @DisplayName("태그 시각 메타 부분 갱신 — color 만 변경 시 note 보존")
    void updateMeta_PartialUpdate_PreservesNote() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            tagService.createTag(TagInput.builder()
                    .name("Income").instruments(List.of()).build());
            tagService.updateMeta("Income", TagMetaInput.builder()
                    .color("blue").note("초기 메모").build());

            // 1차 후 color 만 변경
            tagService.updateMeta("Income", TagMetaInput.builder()
                    .color("red").build());

            Tag reloaded = tagRepository.findByUserAndName(testUser, "Income").orElseThrow();
            assertThat(reloaded.getColor()).isEqualTo("red");
            assertThat(reloaded.getNote()).isEqualTo("초기 메모");
        }
    }

    @Test
    @DisplayName("태그 삭제 시 정확한 태그-종목 매핑만 삭제")
    void deleteTag_CorrectMappingDeleted() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);

            // "Tech" 태그에 AAPL, GOOGL 추가
            tagService.createTag(TagInput.builder()
                    .name("Tech")
                    .instruments(List.of(appleStock.getTicker(), googleStock.getTicker()))
                    .build());

            entityManager.flush();
            entityManager.clear();

            // "Tech"에서 AAPL만 제거
            tagService.deleteTag(appleStock.getTicker(), "Tech");

            entityManager.flush();
            entityManager.clear();

            // "Tech" 태그에는 GOOGL만 남아야 함
            Tag tech = tagRepository.findByUserAndName(testUser, "Tech").orElseThrow();
            assertThat(tech.getInstrumentTags()).hasSize(1);
            assertThat(tech.getInstrumentTags().get(0).getInstrument().getTicker())
                    .isEqualTo(googleStock.getTicker());
        }
    }
}
