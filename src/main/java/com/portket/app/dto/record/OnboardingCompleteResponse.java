package com.portket.app.dto.record;

import java.time.Instant;

/**
 * PUT /api/users/me/onboarding/complete 응답. 멱등 — 두 번째 호출에도 동일한 onboardedAt 을 돌려준다.
 */
public record OnboardingCompleteResponse(Instant onboardedAt) {}
