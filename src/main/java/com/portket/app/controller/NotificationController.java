package com.portket.app.controller;

import com.portket.app.dto.NotificationOutput;
import com.portket.app.dto.record.UnreadCountOutput;
import com.portket.app.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @GetMapping
    public ResponseEntity<List<NotificationOutput>> list(
            @RequestParam(name = "unreadOnly", defaultValue = "false") boolean unreadOnly) {
        return ResponseEntity.ok(
                notificationService.listForCurrentUser(unreadOnly).stream()
                        .map(NotificationOutput::of)
                        .toList());
    }

    @GetMapping("/unread-count")
    public ResponseEntity<UnreadCountOutput> unreadCount() {
        return ResponseEntity.ok(new UnreadCountOutput(notificationService.unreadCountForCurrentUser()));
    }

    @PutMapping("/{id}/read")
    public ResponseEntity<NotificationOutput> markRead(@PathVariable Long id) {
        return ResponseEntity.ok(NotificationOutput.of(notificationService.markRead(id)));
    }
}
