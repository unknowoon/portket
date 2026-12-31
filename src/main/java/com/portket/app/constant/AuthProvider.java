package com.portket.app.constant;

import java.util.Arrays;

/**
 * OAuth 제공자 식별자. users.provider 컬럼이 이 enum 이름을 그대로 저장한다(@Enumerated STRING).
 * DB CHECK 제약은 두지 않는다 — 코드 레이어에서 OAuthAttributes.of() 가 허용 값만 통과시킨다.
 * 확장 시 OAuthAttributes.of() 의 분기와 이 enum 을 함께 갱신해야 한다.
 */
public enum AuthProvider {
    GOOGLE,

    /**
     * dev 프로필 전용 테스트 로그인(DevAuthController)이 만드는 유저의 provider.
     * OAuth 흐름으로는 생성되지 않으므로 fromRegistrationId 매핑 대상에서 제외한다.
     */
    DEV;

    /**
     * Spring Security registrationId(소문자 "google")를 enum 으로 매핑.
     * 미지원 값은 IllegalArgumentException 으로, OAuth2AuthenticationException 으로 감싸는 책임은 호출 측.
     */
    public static AuthProvider fromRegistrationId(String registrationId) {
        return Arrays.stream(values())
                .filter(p -> p != DEV)
                .filter(p -> p.name().equalsIgnoreCase(registrationId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported OAuth registrationId: " + registrationId));
    }
}
