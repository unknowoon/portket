package com.portket.security.oauth2;

import com.portket.security.jwt.JwtUtil;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.List;

@Setter
@Slf4j
public class CustomOAuth2SuccessHandler implements AuthenticationSuccessHandler {

    private final JwtUtil jwtUtil;
    private final CookieOAuth2AuthorizationRequestRepository authRequestRepository;
    
    @Value("${app.cookie.secure:false}")
    private boolean cookieSecure;

    @Value("${app.frontend.url:http://localhost:3000}")
    private String frontendUrl;

    // CORS 와 동일한 origin 목록을 redirect_uri 화이트리스트로도 재사용한다.
    // 외부 도메인으로의 Open Redirect 를 막기 위한 단일 진실 원천(single source of truth).
    @Value("${app.cors.allowed-origins:}")
    private String allowedOriginsCsv;

    public CustomOAuth2SuccessHandler(JwtUtil jwtUtil,
                                      CookieOAuth2AuthorizationRequestRepository authRequestRepository) {
        this.jwtUtil = jwtUtil;
        this.authRequestRepository = authRequestRepository;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {

        // 쿠키에서 OAuth2AuthorizationRequest 제거하며 가져오기
        OAuth2AuthorizationRequest oAuth2Request =
                authRequestRepository.removeAuthorizationRequest(request, response);

        // JWT 생성 로직: OAuth2User로부터 이메일 획득 후 토큰 생성
        OAuth2User oAuth2User = (OAuth2User) authentication.getPrincipal();
        String email = oAuth2User.getAttribute("email");

        // 액세스 토큰(짧게), 리프레시 토큰(길게) 생성
        String accessToken = jwtUtil.generateToken(email);         // 예: 15분 ~ 1시간
        String refreshToken = jwtUtil.generateRefreshToken(email); // 예: 7일

        // -------------------------------------------------------
        // 1) 액세스 토큰 - HttpOnly = true로 변경 (보안 강화)
        // -------------------------------------------------------
        Cookie accessTokenCookie = new Cookie("access_token", accessToken);
        accessTokenCookie.setHttpOnly(true);
        accessTokenCookie.setSecure(cookieSecure);
        accessTokenCookie.setPath("/");
        accessTokenCookie.setMaxAge(24 * 60 * 60); // 1일
        accessTokenCookie.setAttribute("SameSite", "Lax");
        response.addCookie(accessTokenCookie);

        // -------------------------------------------------------
        // 2) 리프레시 토큰 - HttpOnly = true
        // -------------------------------------------------------
        Cookie refreshTokenCookie = new Cookie("refresh_token", refreshToken);
        refreshTokenCookie.setHttpOnly(true);
        refreshTokenCookie.setSecure(cookieSecure);
        refreshTokenCookie.setPath("/");
        refreshTokenCookie.setMaxAge(14 * 24 * 60 * 60); // 14일
        refreshTokenCookie.setAttribute("SameSite", "Lax");
        response.addCookie(refreshTokenCookie);

        // 원래 가려던 URL 가져오기
        String redirectUrl = getRedirectUrl(oAuth2Request);
        response.sendRedirect(redirectUrl);
    }

    private String getRedirectUrl(OAuth2AuthorizationRequest oAuth2Request) {
        // oAuth2Request.getRedirectUri()는 OAuth2 콜백 URL(/login/oauth2/code/google)이므로 사용 금지 (무한 루프 발생)
        // 프론트엔드에서 additionalParameters로 전달한 redirect_uri를 우선 사용하되,
        // app.cors.allowed-origins 화이트리스트와 동일 origin 인 경우에만 허용한다 — 그렇지 않으면 Open Redirect.
        if (oAuth2Request != null) {
            Object customRedirect = oAuth2Request.getAdditionalParameters().get("redirect_uri");
            if (customRedirect instanceof String redirectUri && !redirectUri.isBlank()
                    && isAllowedOrigin(redirectUri)) {
                return redirectUri;
            }
        }
        return frontendUrl;
    }

    /**
     * redirect_uri 의 origin(scheme+host+port)이 app.cors.allowed-origins 에 포함되는지 검사.
     * URI 파싱 실패·null·미허용 origin 모두 false 로 처리해 frontendUrl 폴백을 강제한다.
     */
    private boolean isAllowedOrigin(String redirectUri) {
        if (allowedOriginsCsv == null || allowedOriginsCsv.isBlank()) {
            return false;
        }
        URI candidate;
        try {
            candidate = new URI(redirectUri);
        } catch (URISyntaxException e) {
            log.warn("Redirect not permitted");
            return false;
        }
        if (candidate.getScheme() == null || candidate.getHost() == null) {
            return false;
        }
        String candidateOrigin = buildOrigin(candidate);
        List<String> allowed = Arrays.stream(allowedOriginsCsv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
        for (String origin : allowed) {
            try {
                if (buildOrigin(new URI(origin)).equalsIgnoreCase(candidateOrigin)) {
                    return true;
                }
            } catch (URISyntaxException ignore) {
                // 설정 오타는 무시 — 다음 후보 검사 계속.
            }
        }
        log.warn("Redirect not permitted");
        return false;
    }

    private static String buildOrigin(URI uri) {
        int port = uri.getPort();
        return uri.getScheme().toLowerCase() + "://" + uri.getHost().toLowerCase()
                + (port == -1 ? "" : ":" + port);
    }
}
