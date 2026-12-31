package com.portket.app.controller;

import com.portket.app.constant.AuthProvider;
import com.portket.app.domain.User;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.service.UserService;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.portket.security.jwt.JwtUtil;
import com.portket.util.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.*;
import jakarta.servlet.http.Cookie;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("UserController 테스트")
class UserControllerTest {
    
    @Autowired
    private MockMvc mockMvc;
    
    @MockBean
    private UserService userService;
    
    @MockBean
    private JwtUtil jwtUtil;
    
    @MockBean
    private com.portket.security.CustomUserDetailsService customUserDetailsService;

    @MockBean
    private InvestorProfileRepository investorProfileRepository;

    @MockBean
    private PortfolioRepository portfolioRepository;

    private User testUser;
    private static final Instant CREATED_AT = Instant.parse("2026-05-01T00:00:00Z");

    @BeforeEach
    void setUp() {
        testUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .provider(AuthProvider.GOOGLE)
                .profilePicture("https://lh3.googleusercontent.com/a/default-picture")
                .createdAt(CREATED_AT)
                .updatedAt(CREATED_AT)
                .build();
                
        // Mock JWT authentication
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
    @DisplayName("현재 사용자 정보 조회 성공 - 성향 진단 미완료 사용자 (onboarding 필요)")
    void getCurrentUser_ProfileNotCompleted() throws Exception {
        // given
        when(userService.getCurrentUser()).thenReturn(testUser);
        when(investorProfileRepository.existsByUserId(1L)).thenReturn(false);
        when(portfolioRepository.countByUserId(1L)).thenReturn(0L);

        // when & then
        mockMvc.perform(get("/api/users/me")
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("test@example.com"))
                .andExpect(jsonPath("$.name").value("Test User"))
                .andExpect(jsonPath("$.profilePicture").value("https://lh3.googleusercontent.com/a/default-picture"))
                .andExpect(jsonPath("$.provider").value("GOOGLE"))
                .andExpect(jsonPath("$.createdAt").value(CREATED_AT.toString()))
                .andExpect(jsonPath("$.investorProfileCompleted").value(false))
                .andExpect(jsonPath("$.portfolioCount").value(0))
                .andExpect(jsonPath("$.onboardedAt").value(nullValue()));

        verify(userService, times(1)).getCurrentUser();
        verify(investorProfileRepository, times(1)).existsByUserId(1L);
        verify(portfolioRepository, times(1)).countByUserId(1L);
    }

    @Test
    @DisplayName("현재 사용자 정보 조회 성공 - 성향 진단 완료 사용자 (onboarding 불필요)")
    void getCurrentUser_ProfileCompleted() throws Exception {
        // given
        Instant onboarded = Instant.parse("2026-05-10T12:00:00Z");
        User onboardedUser = User.builder()
                .id(1L)
                .email("test@example.com")
                .name("Test User")
                .provider(AuthProvider.GOOGLE)
                .profilePicture("https://lh3.googleusercontent.com/a/default-picture")
                .createdAt(CREATED_AT)
                .updatedAt(CREATED_AT)
                .onboardedAt(onboarded)
                .build();
        when(userService.getCurrentUser()).thenReturn(onboardedUser);
        when(investorProfileRepository.existsByUserId(1L)).thenReturn(true);
        when(portfolioRepository.countByUserId(1L)).thenReturn(3L);

        // when & then
        mockMvc.perform(get("/api/users/me")
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.investorProfileCompleted").value(true))
                .andExpect(jsonPath("$.portfolioCount").value(3))
                .andExpect(jsonPath("$.createdAt").value(CREATED_AT.toString()))
                .andExpect(jsonPath("$.onboardedAt").value(onboarded.toString()));
    }

    @Test
    @DisplayName("현재 사용자 정보 조회 실패 - 인증 없음")
    void getCurrentUser_Unauthorized() throws Exception {
        // when & then
        mockMvc.perform(get("/api/users/me")
                .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isUnauthorized());

        verify(userService, never()).getCurrentUser();
    }

    @Test
    @DisplayName("온보딩 완료 처리 - 최초 호출 시 현재 시각 저장 후 반환")
    void completeOnboarding_FirstCall() throws Exception {
        // given
        Instant now = Instant.parse("2026-05-12T11:35:00Z");
        when(userService.completeOnboarding()).thenReturn(now);

        // when & then
        mockMvc.perform(put("/api/users/me/onboarding/complete")
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("access_token", "test-token")))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardedAt").value(now.toString()));

        verify(userService, times(1)).completeOnboarding();
    }

    @Test
    @DisplayName("온보딩 완료 처리 - 멱등성: 이미 완료된 사용자는 기존 시각을 그대로 반환")
    void completeOnboarding_Idempotent() throws Exception {
        // given
        Instant alreadyOnboarded = Instant.parse("2026-05-10T12:00:00Z");
        when(userService.completeOnboarding()).thenReturn(alreadyOnboarded);

        // when & then — 같은 사용자가 두 번 호출해도 동일한 200 + 동일한 시각
        mockMvc.perform(put("/api/users/me/onboarding/complete")
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardedAt").value(alreadyOnboarded.toString()));

        mockMvc.perform(put("/api/users/me/onboarding/complete")
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("access_token", "test-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboardedAt").value(alreadyOnboarded.toString()));
    }

    @Test
    @DisplayName("온보딩 완료 처리 실패 - 인증 없음")
    void completeOnboarding_Unauthorized() throws Exception {
        mockMvc.perform(put("/api/users/me/onboarding/complete")
                .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());

        verify(userService, never()).completeOnboarding();
    }
}