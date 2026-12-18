package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Notification;
import com.brightforth.wallet.repositories.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The notification list of each person: money received, requests paid or declined, top-ups, limit changes. Writing one
 * never fails a payment. If it cannot be saved the payment still stands and only a log line is left.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notifications;

    public record View(String id, String kind, String title, String text, LocalDateTime createdAt, boolean read) {
    }

    public record Page(List<View> items, long unread) {
    }

    private static View view(Notification n) {
        return new View(n.getId(), n.getKind(), n.getTitle(), n.getText(), n.getCreatedAt(), n.getReadAt() != null);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void add(String userId, String kind, String title, String text) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        try {
            Notification n = new Notification();
            n.setUserId(userId);
            n.setKind(kind);
            n.setTitle(title);
            n.setText(text);
            n.setCreatedAt(LocalDateTime.now());
            notifications.save(n);
        } catch (RuntimeException e) {
            log.warn("A notification for userId={} could not be saved: {}", userId, e.getMessage());
        }
    }

    public Page list(String userId) {
        List<View> items = notifications.findTop50ByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(NotificationService::view).toList();
        return new Page(items, notifications.countByUserIdAndReadAtIsNull(userId));
    }

    public long unread(String userId) {
        return notifications.countByUserIdAndReadAtIsNull(userId);
    }

    public void markRead(String userId, String id) {
        Notification n = notifications.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That notification was not found."));
        if (n.getReadAt() == null) {
            n.setReadAt(LocalDateTime.now());
            notifications.save(n);
        }
    }

    public int markAllRead(String userId) {
        List<Notification> open = notifications.findByUserIdAndReadAtIsNull(userId);
        LocalDateTime now = LocalDateTime.now();
        for (Notification n : open) {
            n.setReadAt(now);
        }
        notifications.saveAll(open);
        return open.size();
    }
}
