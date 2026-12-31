package com.portket.app.controller;

import com.portket.app.domain.User;
import com.portket.app.dto.record.OnboardingCompleteResponse;
import com.portket.app.dto.record.UserMeResponse;
import com.portket.app.repository.InvestorProfileRepository;
import com.portket.app.repository.PortfolioRepository;
import com.portket.app.service.UserService;
import com.portket.security.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final InvestorProfileRepository investorProfileRepository;
    private final PortfolioRepository portfolioRepository;

    @GetMapping("/me")
    public ResponseEntity<UserMeResponse> user(@AuthenticationPrincipal CustomUserDetails principal) {
        User currentUser = userService.getCurrentUser();
        boolean profileCompleted = investorProfileRepository.existsByUserId(currentUser.getId());
        long portfolioCount = portfolioRepository.countByUserId(currentUser.getId());

        UserMeResponse body = new UserMeResponse(
                currentUser.getId(),
                currentUser.getEmail(),
                currentUser.getName(),
                currentUser.getProfilePicture(),
                currentUser.getProvider(),
                currentUser.getCreatedAt(),
                profileCompleted,
                portfolioCount,
                currentUser.getOnboardedAt()
        );
        return ResponseEntity.ok(body);
    }

    /** 온보딩 완료를 기록한다. 다시 요청하면 처음 기록한 완료 시각을 반환한다. */
    @PutMapping("/me/onboarding/complete")
    public ResponseEntity<OnboardingCompleteResponse> completeOnboarding(@AuthenticationPrincipal CustomUserDetails principal) {
        Instant onboardedAt = userService.completeOnboarding();
        return ResponseEntity.ok(new OnboardingCompleteResponse(onboardedAt));
    }
}
