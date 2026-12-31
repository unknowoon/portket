package com.portket.security;

import com.portket.app.constant.AuthProvider;
import com.portket.app.domain.User;
import lombok.Builder;
import lombok.Getter;

import java.util.Map;

@Getter
public class OAuthAttributes {

    private final Map<String, Object> attributes;
    private final String nameAttributeKey;
    private final String email;
    private final String name;
    private final String picture;
    private final AuthProvider provider;

    @Builder
    public OAuthAttributes(Map<String, Object> attributes,
                           String nameAttributeKey,
                           String email,
                           String name,
                           String picture,
                           AuthProvider provider) {
        this.attributes = attributes;
        this.nameAttributeKey = nameAttributeKey;
        this.email = email;
        this.name = name;
        this.picture = picture;
        this.provider = provider;
    }

    public static OAuthAttributes of(String registrationId, String userNameAttributeName, Map<String, Object> attributes) {
        AuthProvider provider = AuthProvider.fromRegistrationId(registrationId);
        return switch (provider) {
            case GOOGLE -> ofGoogle(userNameAttributeName, attributes, provider);
            // fromRegistrationId 가 걸러내므로 도달하지 않는다. enum 확장 시 분기 누락을 컴파일러가 잡게 두기 위한 arm.
            case DEV -> throw new IllegalArgumentException("Unsupported OAuth registrationId: " + registrationId);
        };
    }

    private static OAuthAttributes ofGoogle(String userNameAttributeName,
                                            Map<String, Object> attributes,
                                            AuthProvider provider) {
        return OAuthAttributes.builder()
                .nameAttributeKey(userNameAttributeName)
                .email((String) attributes.get("email"))
                .name((String) attributes.get("name"))
                .picture((String) attributes.get("picture"))
                .provider(provider)
                .attributes(attributes)
                .build();
    }

    public User toEntity() {
        return User.builder()
                .email(email)
                .name(name)
                .profilePicture(picture)
                .provider(provider)
                .build();
    }
}
