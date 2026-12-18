package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.ScheduledTopupService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Top-ups that repeat on their own, charged to the saved default card. */
@RestController
@RequestMapping("/api/v1/wallet/topups")
@RequiredArgsConstructor
public class ScheduledTopupController {

    private final ScheduledTopupService topups;

    @GetMapping
    public ResponseEntity<ApiResponse<List<ScheduledTopupService.View>>> list(HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Scheduled top-ups retrieved", topups.list(userId(request))));
    }

    /** Body: {"amount": 20, "frequency": "WEEKLY"}. The first charge is a day away. */
    @PostMapping
    public ResponseEntity<ApiResponse<ScheduledTopupService.View>> create(@RequestBody Map<String, Object> body,
                                                                          Authentication auth, HttpServletRequest request) {
        BigDecimal amount;
        try {
            amount = body.get("amount") == null ? null : new BigDecimal(body.get("amount").toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Enter the amount as a number.");
        }
        return ResponseEntity.ok(ApiResponse.success("Scheduled top-up created", topups.create(userId(request), auth.getName(),
                amount, body.get("frequency") == null ? null : body.get("frequency").toString())));
    }

    @PostMapping("/{id}/pause")
    public ResponseEntity<ApiResponse<ScheduledTopupService.View>> pause(@PathVariable String id, HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Paused", topups.setActive(userId(request), id, false)));
    }

    @PostMapping("/{id}/resume")
    public ResponseEntity<ApiResponse<ScheduledTopupService.View>> resume(@PathVariable String id, HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Resumed", topups.setActive(userId(request), id, true)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> remove(@PathVariable String id, HttpServletRequest request) {
        topups.remove(userId(request), id);
        return ResponseEntity.ok(ApiResponse.success("Scheduled top-up removed"));
    }

    private static String userId(HttpServletRequest request) {
        String userId = (String) request.getAttribute("userId");
        if (userId == null || userId.isBlank()) {
            throw new IllegalStateException("Authenticated request is missing a userId claim. The token may be malformed.");
        }
        return userId;
    }
}
