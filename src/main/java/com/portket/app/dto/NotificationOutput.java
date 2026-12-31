package com.portket.app.dto;

import com.portket.app.constant.NotificationType;
import com.portket.app.domain.Notification;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationOutput {

    private Long id;
    private NotificationType type;
    private String title;
    private String message;
    private String payload;        // 직렬화된 JSON 원본 (프런트에서 파싱)
    private Instant createdAt;
    private Instant readAt;        // null 이면 미읽음

    public static NotificationOutput of(Notification n) {
        return NotificationOutput.builder()
                .id(n.getId())
                .type(n.getType())
                .title(n.getTitle())
                .message(n.getMessage())
                .payload(n.getPayload())
                .createdAt(n.getCreatedAt())
                .readAt(n.getReadAt())
                .build();
    }
}
