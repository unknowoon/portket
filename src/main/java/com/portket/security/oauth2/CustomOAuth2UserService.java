package com.portket.security.oauth2;

import com.portket.app.domain.User;
import com.portket.app.repository.UserRepository;
import com.portket.security.OAuthAttributes;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

import java.util.Collections;

@Service
public class CustomOAuth2UserService extends DefaultOAuth2UserService {

    @Autowired
    private UserRepository userRepository;

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = super.loadUser(userRequest);

        String registrationId = userRequest.getClientRegistration().getRegistrationId();
        String userNameAttributeName = userRequest.getClientRegistration().getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName();

        OAuthAttributes attributes;
        try {
            attributes = OAuthAttributes.of(registrationId, userNameAttributeName, oAuth2User.getAttributes());
        } catch (IllegalArgumentException e) {
            // 미지원 provider — Spring Security 가 401/redirect 로 처리하도록 OAuth2AuthenticationException 으로 감싼다.
            throw new OAuth2AuthenticationException(new OAuth2Error("unsupported_provider"), "Unsupported sign-in provider", e);
        }

        saveOrUpdate(attributes);

        return new DefaultOAuth2User(
                Collections.singleton(new SimpleGrantedAuthority("ROLE_USER")),
                attributes.getAttributes(),
                attributes.getNameAttributeKey()
        );
    }

    private User saveOrUpdate(OAuthAttributes attributes) {
        User user = userRepository.findByEmail(attributes.getEmail())
                .map(existing -> {
                    // 매 로그인마다 OAuth 응답값으로 동기화 — picture URL 만료 대응 + name 변경 반영.
                    existing.updateOAuthProfile(attributes.getProvider(), attributes.getName(), attributes.getPicture());
                    return existing;
                })
                .orElseGet(attributes::toEntity);

        return userRepository.save(user);
    }
}
