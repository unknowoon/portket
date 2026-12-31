package com.portket.app.controller;

import com.portket.app.constant.AuthProvider;
import com.portket.app.domain.User;
import com.portket.app.repository.UserRepository;
import com.portket.security.jwt.JwtUtil;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Profile("dev")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Slf4j
public class DevAuthController {

    private final JwtUtil jwtUtil;
    private final UserRepository userRepository;

    private static final String DEV_USER_EMAIL = "demo@example.com";
    private static final String DEV_USER_NAME = "테스트 유저";

    @Value("${app.cookie.secure:false}")
    private boolean cookieSecure;

    @PostMapping("/dev-login")
    public ResponseEntity<Map<String, Object>> devLogin(HttpServletResponse response) {
        log.info("Local sign-in requested");

        // 테스트 유저가 DB에 없으면 자동 생성
        User user = userRepository.findByEmail(DEV_USER_EMAIL)
                .orElseGet(() -> {
                    log.info("Creating a sample account");
                    User newUser = User.builder()
                            .email(DEV_USER_EMAIL)
                            .name(DEV_USER_NAME)
                            .provider(AuthProvider.DEV)
                            .build();
                    return userRepository.save(newUser);
                });

        // JWT 토큰 생성
        String accessToken = jwtUtil.generateToken(DEV_USER_EMAIL);
        String refreshToken = jwtUtil.generateRefreshToken(DEV_USER_EMAIL);

        // access_token 쿠키 설정
        Cookie accessTokenCookie = new Cookie("access_token", accessToken);
        accessTokenCookie.setHttpOnly(true);
        accessTokenCookie.setSecure(cookieSecure);
        accessTokenCookie.setPath("/");
        accessTokenCookie.setMaxAge(24 * 60 * 60); // 1일
        accessTokenCookie.setAttribute("SameSite", "Strict");
        response.addCookie(accessTokenCookie);

        // refresh_token 쿠키 설정
        Cookie refreshTokenCookie = new Cookie("refresh_token", refreshToken);
        refreshTokenCookie.setHttpOnly(true);
        refreshTokenCookie.setSecure(cookieSecure);
        refreshTokenCookie.setPath("/");
        refreshTokenCookie.setMaxAge(14 * 24 * 60 * 60); // 14일
        refreshTokenCookie.setAttribute("SameSite", "Strict");
        response.addCookie(refreshTokenCookie);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "message", "Dev login successful",
                "name", DEV_USER_NAME,
                "email", DEV_USER_EMAIL
        ));
    }
}
