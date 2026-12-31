package com.portket.app.service;

import com.portket.app.constant.Currency;
import com.portket.app.domain.*;
import com.portket.app.dto.InstrumentOutput;
import com.portket.app.dto.TagInput;
import com.portket.app.dto.TagMetaInput;
import com.portket.app.dto.TagOutput;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.finder.InstrumentFinder;
import com.portket.app.repository.InstrumentRepository;
import com.portket.app.repository.InstrumentTagRepository;
import com.portket.app.repository.TagRepository;
import com.portket.util.system.SecurityUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("TagService 테스트")
class TagServiceTest {

    @Mock
    private TagRepository tagRepository;

    @Mock
    private InstrumentRepository instrumentRepository;

    @Mock
    private InstrumentTagRepository instrumentTagRepository;

    @Mock
    private InstrumentFinder instrumentFinder;

    @InjectMocks
    private TagService tagService;

    private User testUser;
    private Instrument testInstrument;
    private Tag testTag;

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .build();

        testInstrument = Instrument.builder()
                .id(1L)
                .ticker("AAPL")
                .name("Apple Inc.")
                .currentPrice(new BigDecimal("150.00"))
                .currency(Currency.USD)
                .market("NASDAQ")
                .country("US")
                .build();

        testTag = Tag.builder()
                .id(1L)
                .name("Tech")
                .user(testUser)
                .instrumentTags(new ArrayList<>())
                .build();
    }

    // ── createTag ──

    @Test
    @DisplayName("createTag() 정상 — instruments 미포함")
    void createTag_WithoutInstruments() {
        TagInput input = TagInput.builder()
                .name("Growth")
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByName("Growth")).thenReturn(Optional.empty());

            tagService.createTag(input);

            verify(tagRepository, times(1)).save(any(Tag.class));
        }
    }

    @Test
    @DisplayName("createTag() 정상 — instruments 포함")
    void createTag_WithInstruments() {
        TagInput input = TagInput.builder()
                .name("Tech")
                .instruments(List.of("AAPL"))
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByName("Tech")).thenReturn(Optional.empty());
            when(instrumentRepository.findByTicker("AAPL")).thenReturn(Optional.of(testInstrument));

            tagService.createTag(input);

            verify(tagRepository, times(1)).save(any(Tag.class));
            verify(instrumentRepository, times(1)).findByTicker("AAPL");
        }
    }

    @Test
    @DisplayName("createTag() 중복 이름 → IllegalArgumentException")
    void createTag_DuplicateName() {
        TagInput input = TagInput.builder()
                .name("Tech")
                .build();

        when(tagRepository.findByName("Tech")).thenReturn(Optional.of(testTag));

        assertThatThrownBy(() -> tagService.createTag(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("이미 등록된 태그이름입니다");
    }

    // ── deleteTagAll ──

    @Test
    @DisplayName("deleteTagAll() 정상")
    void deleteTagAll_Success() {
        TagInput input = TagInput.builder().name("Tech").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.of(testTag));

            tagService.deleteTagAll(input);

            verify(tagRepository, times(1)).delete(testTag);
        }
    }

    @Test
    @DisplayName("deleteTagAll() 소유자 아닌 경우 → IllegalArgumentException")
    void deleteTagAll_NotOwner() {
        TagInput input = TagInput.builder().name("Tech").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> tagService.deleteTagAll(input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Not exist tag");
        }
    }

    // ── deleteTag ──

    @Test
    @DisplayName("deleteTag() 정상")
    void deleteTag_Success() {
        InstrumentTag instrumentTag = InstrumentTag.builder()
                .id(1L).tag(testTag).instrument(testInstrument).build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.of(testTag));
            when(instrumentRepository.findByTicker("AAPL")).thenReturn(Optional.of(testInstrument));
            when(instrumentTagRepository.findByInstrumentAndTag(testInstrument, testTag))
                    .thenReturn(Optional.of(instrumentTag));

            tagService.deleteTag("AAPL", "Tech");

            verify(instrumentTagRepository, times(1)).delete(instrumentTag);
        }
    }

    @Test
    @DisplayName("deleteTag() 없는 매핑 → IllegalArgumentException")
    void deleteTag_NotExist() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.of(testTag));
            when(instrumentRepository.findByTicker("AAPL")).thenReturn(Optional.of(testInstrument));
            when(instrumentTagRepository.findByInstrumentAndTag(testInstrument, testTag))
                    .thenReturn(Optional.empty());

            assertThatThrownBy(() -> tagService.deleteTag("AAPL", "Tech"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Not exist in Tag");
        }
    }

    // ── list ──

    @Test
    @DisplayName("list() 정상")
    void list_Success() {
        Tag tag2 = Tag.builder().id(2L).name("Value").user(testUser).build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findAllByUser(testUser)).thenReturn(List.of(testTag, tag2));

            ListResponse<TagOutput> result = tagService.list();

            assertThat(result.getTotalElements()).isEqualTo(2);
            assertThat(result.getData()).hasSize(2);
            assertThat(result.getData().get(0).getName()).isEqualTo("Tech");
            assertThat(result.getData().get(1).getName()).isEqualTo("Value");
        }
    }

    // ── get ──

    @Test
    @DisplayName("get() 정상")
    void get_Success() {
        InstrumentTag instrumentTag = InstrumentTag.builder()
                .id(1L).tag(testTag).instrument(testInstrument).build();
        testTag.addInstrumentTags(List.of(instrumentTag));

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.of(testTag));

            ListResponse<InstrumentOutput> result = tagService.get("Tech");

            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getData().get(0).getTicker()).isEqualTo("AAPL");
            assertThat(result.getData().get(0).getName()).isEqualTo("Apple Inc.");
        }
    }

    // ── addTag ──

    @Test
    @DisplayName("addTag() 정상")
    void addTag_Success() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.of(testTag));
            when(instrumentFinder.validTicker("AAPL")).thenReturn(testInstrument);

            tagService.addTag("AAPL", "Tech");

            verify(instrumentTagRepository, times(1)).save(any(InstrumentTag.class));
        }
    }

    // ── updateMeta ──

    @Test
    @DisplayName("updateMeta() — color/note 모두 적용")
    void updateMeta_AllFields_Success() {
        TagMetaInput input = TagMetaInput.builder()
                .color("oklch(0.7 0.15 200)")
                .note("기술주 그룹")
                .build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Tech")).thenReturn(Optional.of(testTag));

            tagService.updateMeta("Tech", input);

            assertThat(testTag.getColor()).isEqualTo("oklch(0.7 0.15 200)");
            assertThat(testTag.getNote()).isEqualTo("기술주 그룹");
        }
    }

    @Test
    @DisplayName("updateMeta() — null 인 필드는 기존 값 보존")
    void updateMeta_NullField_PreservesExisting() {
        Tag prefilled = Tag.builder()
                .id(2L).name("Pre").user(testUser)
                .color("blue").note("기존 메모")
                .instrumentTags(new ArrayList<>())
                .build();

        TagMetaInput input = TagMetaInput.builder().note("새 메모").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Pre")).thenReturn(Optional.of(prefilled));

            tagService.updateMeta("Pre", input);

            assertThat(prefilled.getColor()).isEqualTo("blue");
            assertThat(prefilled.getNote()).isEqualTo("새 메모");
        }
    }

    @Test
    @DisplayName("updateMeta() — 모든 필드 null 인 요청 거부")
    void updateMeta_AllNull_ThrowsException() {
        assertThatThrownBy(() -> tagService.updateMeta("Tech", TagMetaInput.builder().build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("At least one");
    }

    @Test
    @DisplayName("updateMeta() — 다른 사용자 소유 태그 차단")
    void updateMeta_NotOwner_ThrowsException() {
        TagMetaInput input = TagMetaInput.builder().color("red").build();

        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getCurrentUserOrThrow).thenReturn(testUser);
            when(tagRepository.findByUserAndName(testUser, "Other")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> tagService.updateMeta("Other", input))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Not exist tag");
        }
    }
}
