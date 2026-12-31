package com.portket.app.domain;

import com.portket.app.constant.AuthProvider;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Getter
@ToString
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@SuperBuilder
@Entity
@Table(name = "users")
public class User extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AuthProvider provider;

    // OAuth 프로필 이미지 URL. Google CDN URL 길이 안전 마진을 위해 512.
    // 회전·만료형 URL 이므로 로그인할 때마다 updateOAuthProfile 로 갱신한다.
    @Column(name = "profile_picture", length = 512)
    private String profilePicture;

    @Column(name = "onboarded_at")
    private Instant onboardedAt;

    public void changeName(String name) {
        this.name = name;
    }

    /**
     * 로그인 시 OAuth 응답으로 받은 프로필 정보를 최신값으로 동기화.
     * picture URL 은 회전·만료되므로 매 로그인마다 갱신한다.
     * provider 는 한 번 정해지면 변경되지 않는 가정 — 호출 측 책임.
     */
    public void updateOAuthProfile(AuthProvider provider, String name, String profilePicture) {
        if (provider != null) this.provider = provider;
        if (name != null)     this.name = name;
        // picture 는 null 이 의미 있는 값(프로필 사진 제거)일 수 있으나, 현재 단계에선 null 도 허용해 그대로 갱신.
        this.profilePicture = profilePicture;
    }

    /**
     * 온보딩 완료 표시. 이미 set 된 경우 덮어쓰지 않아 멱등성을 보장한다.
     * 호출 측에서 트랜잭션 안에서 사용해야 더티 체킹으로 영속된다.
     */
    public void completeOnboardingIfAbsent(Instant now) {
        if (this.onboardedAt == null) {
            this.onboardedAt = now;
        }
    }
}
