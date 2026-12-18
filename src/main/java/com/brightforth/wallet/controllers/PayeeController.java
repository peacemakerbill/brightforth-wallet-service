package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.PayeeService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Saved recipients: other wallets, bank accounts, mobile money numbers and crypto addresses. */
@RestController
@RequestMapping("/api/v1/wallet/payees")
@RequiredArgsConstructor
public class PayeeController {

    private final PayeeService payees;

    @GetMapping
    public ResponseEntity<ApiResponse<List<PayeeService.View>>> list(HttpServletRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Recipients retrieved", payees.list(userId(request))));
    }

    /** Body: {"name": "Mum", "provider": "WALLET", "details": {"email": "mum@example.com"}}. */
    @PostMapping
    public ResponseEntity<ApiResponse<PayeeService.View>> add(@RequestBody Map<String, Object> body,
                                                              HttpServletRequest request) {
        Map<String, String> details = new LinkedHashMap<>();
        if (body.get("details") instanceof Map<?, ?> raw) {
            for (Map.Entry<?, ?> e : raw.entrySet()) {
                details.put(String.valueOf(e.getKey()), e.getValue() == null ? null : String.valueOf(e.getValue()));
            }
        }
        return ResponseEntity.ok(ApiResponse.success("Recipient saved", payees.add(userId(request),
                body.get("name") == null ? null : body.get("name").toString(),
                body.get("provider") == null ? null : body.get("provider").toString(), details)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> remove(@PathVariable String id, HttpServletRequest request) {
        payees.remove(userId(request), id);
        return ResponseEntity.ok(ApiResponse.success("Recipient removed"));
    }

    private static String userId(HttpServletRequest request) {
        String userId = (String) request.getAttribute("userId");
        if (userId == null || userId.isBlank()) {
            throw new IllegalStateException("Authenticated request is missing a userId claim. The token may be malformed.");
        }
        return userId;
    }
}
