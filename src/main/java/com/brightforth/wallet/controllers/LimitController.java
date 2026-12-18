package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.LimitService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/wallet/limits")
@RequiredArgsConstructor
public class LimitController {

    private final LimitService limits;

    @GetMapping
    public ResponseEntity<ApiResponse<LimitService.Limits>> get(Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Limits retrieved", limits.limits(auth.getName())));
    }

    /** Body: {"dailyUsd": 300}. Send null or leave it out to remove your own limit. Needs a fresh password confirmation. */
    @PostMapping
    public ResponseEntity<ApiResponse<LimitService.Limits>> set(@RequestBody Map<String, Object> body, Authentication auth,
                                                                HttpServletRequest request) {
        BigDecimal daily;
        try {
            daily = body.get("dailyUsd") == null ? null : new BigDecimal(body.get("dailyUsd").toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Enter the limit as a number.");
        }
        return ResponseEntity.ok(ApiResponse.success("Limit saved",
                limits.setDaily((String) request.getAttribute("userId"), auth.getName(), daily)));
    }
}
