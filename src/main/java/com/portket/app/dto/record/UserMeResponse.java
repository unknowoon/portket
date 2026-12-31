package com.portket.app.dto.record;

import com.portket.app.constant.AuthProvider;

import java.time.Instant;

/** 현재 사용자의 프로필, 온보딩 완료 시각과 보유 포트폴리오 수를 반환한다. */
public record UserMeResponse(
        Long id,
        String email,
        String name,
        String profilePicture,
        AuthProvider provider,
        Instant createdAt,
        boolean investorProfileCompleted,
        long portfolioCount,
        Instant onboardedAt
) {}
