package com.portket.app.service;

import com.portket.app.domain.User;
import com.portket.app.repository.UserRepository;
import com.portket.util.system.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {
    
    private final UserRepository userRepository;
    
    @Transactional(readOnly = true)
    public User getCurrentUser() {
        return SecurityUtils.getCurrentUserOrThrow();
    }
    
    @Transactional
    public User updateUserName(String newName) {
        User user = SecurityUtils.getCurrentUserOrThrow();
        user.changeName(newName);
        return userRepository.save(user);
    }
    
    @Transactional(readOnly = true)
    public User findById(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + id));
    }
    
    @Transactional(readOnly = true)
    public User findByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found with email: " + email));
    }

    /**
     * 온보딩 완료 처리. 이미 완료된 경우 기존 시각을 그대로 반환하여 멱등성을 보장한다.
     * SecurityContext 에 담긴 User 는 detached 이므로 영속 사본을 재조회해 더티 체킹에 태운다.
     */
    @Transactional
    public Instant completeOnboarding() {
        Long currentUserId = SecurityUtils.getCurrentUserOrThrow().getId();
        User user = userRepository.findById(currentUserId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + currentUserId));
        user.completeOnboardingIfAbsent(Instant.now());
        return user.getOnboardedAt();
    }
}