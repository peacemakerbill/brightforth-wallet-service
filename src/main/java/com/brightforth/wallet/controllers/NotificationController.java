package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/wallet/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notifications;

    private static String userId(HttpServletRequest request) {
        return (String) request.getAttribute("userId");
    }

    @GetMapping
    public ResponseEntity<ApiResponse<NotificationService.Page>> list(HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Notifications retrieved", notifications.list(userId(request))));
    }

    /** Just the number, so a screen can show a badge without loading the list. */
    @GetMapping("/unread")
    public ResponseEntity<ApiResponse<Map<String, Long>>> unread(HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Unread count", Map.of("unread", notifications.unread(userId(request)))));
    }

    @PostMapping("/read-all")
    public ResponseEntity<ApiResponse<Void>> readAll(HttpServletRequest request) {
        notifications.markAllRead(userId(request));
        return ResponseEntity.ok(ApiResponse.success("All marked as read"));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<ApiResponse<Void>> read(@PathVariable String id, HttpServletRequest request) {
        notifications.markRead(userId(request), id);
        return ResponseEntity.ok(ApiResponse.success("Marked as read"));
    }
}
