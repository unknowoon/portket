package com.portket.security;

import com.portket.app.constant.AuthProvider;
import com.portket.app.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OAuthAttributes 매핑")
class OAuthAttributesTest {

    @Test
    @DisplayName("Google attributes 가 email/name/picture/provider 까지 모두 OAuthAttributes 에 매핑된다")
    void google_attributes_매핑() {
        Map<String, Object> attrs = Map.of(
                "sub", "1234567890",
                "email", "user@example.com",
                "name", "지범",
                "picture", "https://lh3.googleusercontent.com/a/AAcHTtest=s96-c"
        );

        OAuthAttributes mapped = OAuthAttributes.of("google", "sub", attrs);

        assertThat(mapped.getEmail()).isEqualTo("user@example.com");
        assertThat(mapped.getName()).isEqualTo("지범");
        assertThat(mapped.getPicture()).isEqualTo("https://lh3.googleusercontent.com/a/AAcHTtest=s96-c");
        assertThat(mapped.getProvider()).isEqualTo(AuthProvider.GOOGLE);
        assertThat(mapped.getNameAttributeKey()).isEqualTo("sub");
    }

    @Test
    @DisplayName("Google attributes 에 picture 가 없어도 매핑은 성공하고 picture 는 null 로 남는다")
    void google_picture_없을때_null() {
        Map<String, Object> attrs = Map.of(
                "sub", "1",
                "email", "no-pic@example.com",
                "name", "프로필없음"
        );

        OAuthAttributes mapped = OAuthAttributes.of("google", "sub", attrs);

        assertThat(mapped.getPicture()).isNull();
        assertThat(mapped.getProvider()).isEqualTo(AuthProvider.GOOGLE);
    }

    @Test
    @DisplayName("toEntity 는 신규 사용자에 provider 와 profilePicture 를 함께 채운다")
    void toEntity_provider_profilePicture_세팅() {
        OAuthAttributes mapped = OAuthAttributes.of("google", "sub", Map.of(
                "sub", "1",
                "email", "new@example.com",
                "name", "신규",
                "picture", "https://lh3.googleusercontent.com/a/new"
        ));

        User entity = mapped.toEntity();

        assertThat(entity.getEmail()).isEqualTo("new@example.com");
        assertThat(entity.getName()).isEqualTo("신규");
        assertThat(entity.getProvider()).isEqualTo(AuthProvider.GOOGLE);
        assertThat(entity.getProfilePicture()).isEqualTo("https://lh3.googleusercontent.com/a/new");
    }

    @Test
    @DisplayName("미지원 registrationId 는 IllegalArgumentException — 호출 측에서 OAuth2AuthenticationException 으로 감싸야 한다")
    void 미지원_provider_예외() {
        assertThatThrownBy(() ->
                OAuthAttributes.of("kakao", "id", Map.of("id", "1"))
        ).isInstanceOf(IllegalArgumentException.class)
         .hasMessageContaining("kakao");
    }

    @Test
    @DisplayName("DEV 는 OAuth registrationId 로 매핑되지 않는다 — dev 로그인 전용 값")
    void dev_provider_는_registrationId_매핑_제외() {
        assertThatThrownBy(() ->
                AuthProvider.fromRegistrationId("dev")
        ).isInstanceOf(IllegalArgumentException.class)
         .hasMessageContaining("dev");
    }

    @Test
    @DisplayName("User.updateOAuthProfile 은 매 호출마다 picture 를 최신값으로 교체한다 — 만료 URL 대응")
    void updateOAuthProfile_picture_갱신() {
        User user = User.builder()
                .id(1L)
                .email("u@example.com")
                .name("초기")
                .provider(AuthProvider.GOOGLE)
                .profilePicture("https://old.example/old.png")
                .build();

        user.updateOAuthProfile(AuthProvider.GOOGLE, "갱신된 이름", "https://new.example/new.png");

        assertThat(user.getName()).isEqualTo("갱신된 이름");
        assertThat(user.getProfilePicture()).isEqualTo("https://new.example/new.png");
        assertThat(user.getProvider()).isEqualTo(AuthProvider.GOOGLE);
    }
}
