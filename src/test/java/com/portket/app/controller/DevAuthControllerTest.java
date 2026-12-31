package com.portket.app.controller;

import com.portket.app.constant.AuthProvider;
import com.portket.app.domain.User;
import com.portket.app.repository.UserRepository;
import com.portket.config.TestSecurityConfig;
import com.portket.security.CustomUserDetailsService;
import com.portket.security.jwt.JwtAuthenticationFilter;
import com.portket.security.jwt.JwtUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DevAuthController.class)
@Import(TestSecurityConfig.class)
@ActiveProfiles("dev")
@DisplayName("DevAuthController 테스트")
class DevAuthControllerTest {

    private static final String DEV_USER_EMAIL = "demo@example.com";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private JwtUtil jwtUtil;

    @MockBean
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @MockBean
    private CustomUserDetailsService customUserDetailsService;

    @MockBean
    private UserRepository userRepository;

    @Test
    @DisplayName("테스트 유저 자동 생성 시 provider 를 채운다 - users.provider 가 NOT NULL")
    void devLogin_테스트유저_생성_시_provider_설정() throws Exception {
        // Arrange
        when(userRepository.findByEmail(DEV_USER_EMAIL)).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtUtil.generateToken(anyString())).thenReturn("access-token");
        when(jwtUtil.generateRefreshToken(anyString())).thenReturn("refresh-token");

        // Act
        mockMvc.perform(post("/api/auth/dev-login"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.email").value(DEV_USER_EMAIL));

        // Assert
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertThat(saved.getValue().getProvider()).isEqualTo(AuthProvider.DEV);
        assertThat(saved.getValue().getEmail()).isEqualTo(DEV_USER_EMAIL);
    }

    @Test
    @DisplayName("테스트 유저가 이미 있으면 다시 생성하지 않는다")
    void devLogin_기존_유저_재사용() throws Exception {
        // Arrange
        User existing = User.builder()
                .email(DEV_USER_EMAIL)
                .name("테스트 유저")
                .provider(AuthProvider.DEV)
                .build();
        when(userRepository.findByEmail(DEV_USER_EMAIL)).thenReturn(Optional.of(existing));
        when(jwtUtil.generateToken(anyString())).thenReturn("access-token");
        when(jwtUtil.generateRefreshToken(anyString())).thenReturn("refresh-token");

        // Act
        mockMvc.perform(post("/api/auth/dev-login"))
                .andExpect(status().isOk());

        // Assert
        verify(userRepository, never()).save(any(User.class));
    }
}
