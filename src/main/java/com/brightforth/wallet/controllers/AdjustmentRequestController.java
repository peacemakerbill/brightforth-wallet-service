package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.AdjustmentApprovalService;
import com.brightforth.wallet.services.AdminAlertService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** Balance adjustments that need a second person, and the alerts finance staff start their day with. */
@RestController
@RequestMapping("/api/v1/admin/wallet")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
@RequiredArgsConstructor
public class AdjustmentRequestController {

    private final AdjustmentApprovalService approvals;
    private final AdminAlertService alerts;

    /** Body: {"email": "who@example.com", "type": "CREDIT", "amount": 250, "reason": "Duplicate charge on 14 Dec"}. */
    @PostMapping("/adjustment-requests")
    public ResponseEntity<ApiResponse<AdjustmentApprovalService.View>> create(@RequestBody Map<String, Object> body,
                                                                              Authentication auth) {
        BigDecimal amount;
        try {
            amount = body.get("amount") == null ? null : new BigDecimal(body.get("amount").toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Enter the amount as a number.");
        }
        return ResponseEntity.ok(ApiResponse.success("Adjustment requested", approvals.create(auth.getName(),
                text(body.get("email")), text(body.get("type")), amount, text(body.get("reason")))));
    }

    /** ?status=PENDING (the default), APPLIED, REJECTED, FAILED or ALL. */
    @GetMapping("/adjustment-requests")
    public ResponseEntity<ApiResponse<List<AdjustmentApprovalService.View>>> list(@RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.success("Adjustment requests retrieved", approvals.list(status)));
    }

    /** Needs a fresh password confirmation, and a different staff member than the one who asked. */
    @PostMapping("/adjustment-requests/{id}/approve")
    public ResponseEntity<ApiResponse<AdjustmentApprovalService.View>> approve(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Adjustment applied", approvals.approve(auth.getName(), id)));
    }

    /** Body: {"note": "Why it is rejected"}. */
    @PostMapping("/adjustment-requests/{id}/reject")
    public ResponseEntity<ApiResponse<AdjustmentApprovalService.View>> reject(@PathVariable String id,
                                                                              @RequestBody Map<String, Object> body, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Adjustment rejected", approvals.reject(auth.getName(), id, text(body.get("note")))));
    }

    @GetMapping("/alerts")
    public ResponseEntity<ApiResponse<List<AdminAlertService.Alert>>> alerts() {
        return ResponseEntity.ok(ApiResponse.success("Alerts retrieved", alerts.current()));
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
