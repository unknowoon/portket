package com.portket.app.controller;

import com.portket.app.dto.InstrumentOutput;
import com.portket.app.dto.TagInput;
import com.portket.app.dto.TagMetaInput;
import com.portket.app.dto.TagOutput;
import com.portket.app.dto.http.ListResponse;
import com.portket.app.service.TagService;
import com.portket.config.TestSecurityConfig;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.exception.GlobalExceptionHandler;
import com.portket.security.CustomUserDetailsService;
import com.portket.security.jwt.JwtUtil;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TagController.class)
@Import({TestSecurityConfig.class, GlobalExceptionHandler.class})
@DisplayName("TagController 테스트")
class TagControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TagService tagService;

    @MockBean
    private JwtUtil jwtUtil;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @BeforeEach
    void setUp() {
        lenient().when(jwtUtil.getEmailFromToken("test-token")).thenReturn("testuser@example.com");
        lenient().when(jwtUtil.validateToken("test-token", "testuser@example.com")).thenReturn(true);
        lenient().when(customUserDetailsService.loadUserByUsername("testuser@example.com"))
                .thenReturn(org.springframework.security.core.userdetails.User.builder()
                        .username("testuser@example.com")
                        .password("password")
                        .authorities("ROLE_USER")
                        .build());
    }

    @Test
    @DisplayName("태그 전체 조회 성공")
    void list_Success() throws Exception {
        ListResponse<TagOutput> response = ListResponse.<TagOutput>builder()
                .totalElements(2)
                .data(List.of(
                        TagOutput.builder().name("기술주").build(),
                        TagOutput.builder().name("배당주").build()
                ))
                .build();

        when(tagService.list()).thenReturn(response);

        mockMvc.perform(get("/api/tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        verify(tagService, times(1)).list();
    }

    @Test
    @DisplayName("태그별 종목 조회 성공")
    void get_Success() throws Exception {
        ListResponse<InstrumentOutput> response = ListResponse.<InstrumentOutput>builder()
                .totalElements(1)
                .data(List.of(InstrumentOutput.builder().id(1L).name("Apple").ticker("AAPL").build()))
                .build();

        when(tagService.get("기술주")).thenReturn(response);

        mockMvc.perform(get("/api/tags/{name}", "기술주")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));

        verify(tagService, times(1)).get("기술주");
    }

    @Test
    @DisplayName("태그 생성 성공")
    void createTag_Success() throws Exception {
        TagInput input = TagInput.builder()
                .name("기술주")
                .instruments(List.of("AAPL", "GOOGL"))
                .build();

        doNothing().when(tagService).createTag(any(TagInput.class));

        mockMvc.perform(post("/api/tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated());

        verify(tagService, times(1)).createTag(any(TagInput.class));
    }

    @Test
    @DisplayName("태그 전체 삭제 성공")
    void deleteTagAll_Success() throws Exception {
        TagInput input = TagInput.builder()
                .name("기술주")
                .build();

        doNothing().when(tagService).deleteTagAll(any(TagInput.class));

        mockMvc.perform(delete("/api/tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(tagService, times(1)).deleteTagAll(any(TagInput.class));
    }

    @Test
    @DisplayName("종목에서 태그 제거 성공")
    void deleteTag_Success() throws Exception {
        doNothing().when(tagService).deleteTag("AAPL", "기술주");

        mockMvc.perform(delete("/api/tags/{ticker}/from/{name}", "AAPL", "기술주")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(tagService, times(1)).deleteTag("AAPL", "기술주");
    }

    @Test
    @DisplayName("종목에 태그 추가 성공")
    void addTag_Success() throws Exception {
        doNothing().when(tagService).addTag("AAPL", "기술주");

        mockMvc.perform(post("/api/tags/{ticker}/from/{name}", "AAPL", "기술주")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isCreated());

        verify(tagService, times(1)).addTag("AAPL", "기술주");
    }

    @Test
    @DisplayName("태그 조회 실패 - 인증 없음")
    void list_Unauthorized() throws Exception {
        mockMvc.perform(get("/api/tags")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(tagService, never()).list();
    }

    @Test
    @DisplayName("태그별 종목 조회 실패 - 존재하지 않는 태그")
    void get_NotFound() throws Exception {
        when(tagService.get("없는태그"))
                .thenThrow(new BizException(ErrorCode.NOT_FOUND, "태그를 찾을 수 없습니다."));

        mockMvc.perform(get("/api/tags/{name}", "없는태그")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("태그를 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("태그 삭제 실패 - 존재하지 않는 태그")
    void deleteTagAll_NotFound() throws Exception {
        TagInput input = TagInput.builder()
                .name("없는태그")
                .build();

        doThrow(new BizException(ErrorCode.NOT_FOUND, "삭제할 태그를 찾을 수 없습니다."))
                .when(tagService).deleteTagAll(any(TagInput.class));

        mockMvc.perform(delete("/api/tags")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("삭제할 태그를 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("종목에 태그 추가 실패 - 존재하지 않는 종목")
    void addTag_InstrumentNotFound() throws Exception {
        doThrow(new BizException(ErrorCode.NOT_FOUND, "종목을 찾을 수 없습니다."))
                .when(tagService).addTag("INVALID", "기술주");

        mockMvc.perform(post("/api/tags/{ticker}/from/{name}", "INVALID", "기술주")
                        .contentType(MediaType.APPLICATION_JSON)
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("종목을 찾을 수 없습니다."));
    }

    @Test
    @DisplayName("태그 시각 메타 갱신 성공 - PATCH /{name}/meta")
    void updateMeta_Success() throws Exception {
        TagMetaInput input = TagMetaInput.builder()
                .color("oklch(0.7 0.15 200)")
                .note("기술주 그룹")
                .build();
        doNothing().when(tagService).updateMeta(eq("기술주"), any(TagMetaInput.class));

        mockMvc.perform(patch("/api/tags/{name}/meta", "기술주")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isNoContent());

        verify(tagService, times(1)).updateMeta(eq("기술주"), any(TagMetaInput.class));
    }

    @Test
    @DisplayName("태그 시각 메타 갱신 실패 - note 길이 초과")
    void updateMeta_NoteTooLong() throws Exception {
        TagMetaInput input = TagMetaInput.builder()
                .note("x".repeat(256))  // @Size(max=255) 위반
                .build();

        mockMvc.perform(patch("/api/tags/{name}/meta", "기술주")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(input))
                        .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isBadRequest());

        verify(tagService, never()).updateMeta(anyString(), any(TagMetaInput.class));
    }
}
