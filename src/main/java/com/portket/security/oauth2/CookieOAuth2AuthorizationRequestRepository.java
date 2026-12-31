package com.portket.security.oauth2;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Cookie 기반 OAuth2AuthorizationRequest 저장소.
 * Stateless 세션 정책에서도 OAuth2 인가 요청을 유지한다.
 *
 * Java SerializationUtils 대신 Jackson JSON 직렬화를 사용하여
 * Deserialization RCE 취약점을 방지한다.
 */
public class CookieOAuth2AuthorizationRequestRepository
        implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    public static final String OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME = "oauth2_auth_request";
    private static final int COOKIE_EXPIRE_SECONDS = 180;
    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final boolean cookieSecure;

    public CookieOAuth2AuthorizationRequestRepository() {
        this(false);
    }

    public CookieOAuth2AuthorizationRequestRepository(boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        Cookie cookie = getCookie(request, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME);
        if (cookie == null) {
            return null;
        }
        return deserialize(cookie.getValue());
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorizationRequest,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        if (authorizationRequest == null) {
            deleteCookie(request, response, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME);
            return;
        }
        String serialized = serialize(authorizationRequest);
        addCookie(response, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME, serialized, COOKIE_EXPIRE_SECONDS);
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                  HttpServletResponse response) {
        OAuth2AuthorizationRequest authRequest = loadAuthorizationRequest(request);
        if (authRequest != null) {
            deleteCookie(request, response, OAUTH2_AUTHORIZATION_REQUEST_COOKIE_NAME);
        }
        return authRequest;
    }

    // ── Cookie 유틸 메서드 ──

    private static Cookie getCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie;
            }
        }
        return null;
    }

    private void addCookie(HttpServletResponse response, String name, String value, int maxAge) {
        Cookie cookie = new Cookie(name, value);
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        cookie.setSecure(cookieSecure);
        cookie.setMaxAge(maxAge);
        cookie.setAttribute("SameSite", "Lax");
        response.addCookie(cookie);
    }

    private static void deleteCookie(HttpServletRequest request, HttpServletResponse response, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                Cookie cleared = new Cookie(name, "");
                cleared.setPath("/");
                cleared.setMaxAge(0);
                cleared.setHttpOnly(true);
                response.addCookie(cleared);
            }
        }
    }

    // ── JSON 기반 직렬화/역직렬화 (SerializationUtils 대체) ──

    private static String serialize(OAuth2AuthorizationRequest request) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("authorizationUri", request.getAuthorizationUri());
        map.put("clientId", request.getClientId());
        map.put("redirectUri", request.getRedirectUri());
        map.put("scopes", request.getScopes());
        map.put("state", request.getState());
        map.put("additionalParameters", request.getAdditionalParameters());
        map.put("authorizationRequestUri", request.getAuthorizationRequestUri());
        map.put("attributes", request.getAttributes());
        try {
            byte[] json = objectMapper.writeValueAsBytes(map);
            return Base64.getUrlEncoder().encodeToString(json);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize OAuth2AuthorizationRequest to JSON", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static OAuth2AuthorizationRequest deserialize(String base64) {
        try {
            byte[] json = Base64.getUrlDecoder().decode(base64);
            Map<String, Object> map = objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});

            List<String> scopesList = (List<String>) map.getOrDefault("scopes", Collections.emptyList());
            Map<String, Object> additionalParameters =
                    (Map<String, Object>) map.getOrDefault("additionalParameters", Collections.emptyMap());
            Map<String, Object> attributes =
                    (Map<String, Object>) map.getOrDefault("attributes", Collections.emptyMap());

            return OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri((String) map.get("authorizationUri"))
                    .clientId((String) map.get("clientId"))
                    .redirectUri((String) map.get("redirectUri"))
                    .scopes(new LinkedHashSet<>(scopesList))
                    .state((String) map.get("state"))
                    .additionalParameters(additionalParameters)
                    .authorizationRequestUri((String) map.get("authorizationRequestUri"))
                    .attributes(attrs -> attrs.putAll(attributes))
                    .build();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to deserialize OAuth2AuthorizationRequest from JSON", e);
        }
    }
}
