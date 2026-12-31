package com.portket.app.service;

import com.portket.app.constant.NotificationType;
import com.portket.app.domain.Notification;
import com.portket.app.domain.User;
import com.portket.app.repository.NotificationRepository;
import com.portket.exception.BizException;
import com.portket.exception.ErrorCode;
import com.portket.util.system.SecurityUtils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final ObjectMapper objectMapper;

    /** 내부 호출용 — 다른 서비스에서 사용자에게 알림을 남길 때 사용. */
    @Transactional
    public Notification publish(User user, NotificationType type, String title, String message, Object payload) {
        Notification n = Notification.builder()
                .user(user)
                .type(type)
                .title(title)
                .message(message)
                .payload(toJson(payload))
                .build();
        return notificationRepository.save(n);
    }

    @Transactional(readOnly = true)
    public List<Notification> listForCurrentUser(boolean unreadOnly) {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        return unreadOnly
                ? notificationRepository.findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId)
                : notificationRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional(readOnly = true)
    public long unreadCountForCurrentUser() {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        return notificationRepository.countByUserIdAndReadAtIsNull(userId);
    }

    @Transactional
    public Notification markRead(Long id) {
        Long userId = SecurityUtils.getCurrentUserOrThrow().getId();
        Notification n = notificationRepository.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "알림을 찾을 수 없습니다."));
        n.markRead();
        return n;
    }

    private String toJson(Object payload) {
        if (payload == null) return null;
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            log.error("알림을 저장하지 못했습니다.");
            return null;
        }
    }
}
