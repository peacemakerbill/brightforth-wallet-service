package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.repositories.WalletRepository;
import com.brightforth.wallet.services.PaymentRequestService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

/** Asking someone to pay you, and paying what you were asked. */
@RestController
@RequestMapping("/api/v1/wallet/requests")
@RequiredArgsConstructor
public class PaymentRequestController {

    private final PaymentRequestService requests;
    private final WalletRepository wallets;

    /** Body: {"amount": 12.5, "note": "Dinner", "payerEmail": "optional@example.com"}. A "payerUserId" can be sent instead of the email. */
    @PostMapping
    public ResponseEntity<ApiResponse<PaymentRequestService.View>> create(@RequestBody Map<String, Object> body,
                                                                          Authentication auth, HttpServletRequest request) {
        BigDecimal amount;
        try {
            amount = body.get("amount") == null ? null : new BigDecimal(body.get("amount").toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Enter the amount as a number.");
        }
        String payerEmail = text(body.get("payerEmail"));
        String payerUserId = text(body.get("payerUserId"));
        if (payerUserId != null && !payerUserId.isBlank()) {
            payerEmail = wallets.findByUserId(payerUserId.trim())
                    .orElseThrow(() -> new IllegalArgumentException("That person does not have a wallet yet."))
                    .getAccountNumber();
        }
        return ResponseEntity.ok(ApiResponse.success("Request created", requests.create(userId(request), auth.getName(),
                amount, text(body.get("note")), payerEmail)));
    }

    /** The requests you made, and the open ones made for you. */
    @GetMapping
    public ResponseEntity<ApiResponse<PaymentRequestService.Mine>> mine(Authentication auth, HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Requests retrieved", requests.mine(userId(request), auth.getName())));
    }

    /** Open to anyone holding the code. It shows the amount and note and a masked email, nothing more. */
    @GetMapping("/public/{code}")
    public ResponseEntity<ApiResponse<PaymentRequestService.Public>> lookup(@PathVariable String code) {
        return ResponseEntity.ok(ApiResponse.success("Request found", requests.lookup(code)));
    }

    @PostMapping("/{code}/pay")
    public ResponseEntity<ApiResponse<PaymentRequestService.View>> pay(@PathVariable String code, Authentication auth,
                                                                       HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Paid", requests.pay(userId(request), auth.getName(), code)));
    }

    @PostMapping("/{id}/decline")
    public ResponseEntity<ApiResponse<PaymentRequestService.View>> decline(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Declined", requests.decline(auth.getName(), id)));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<PaymentRequestService.View>> cancel(@PathVariable String id, HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Cancelled", requests.cancel(userId(request), id)));
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String userId(HttpServletRequest request) {
        String userId = (String) request.getAttribute("userId");
        if (userId == null || userId.isBlank()) {
            throw new IllegalStateException("Authenticated request is missing a userId claim. The token may be malformed.");
        }
        return userId;
    }
}
