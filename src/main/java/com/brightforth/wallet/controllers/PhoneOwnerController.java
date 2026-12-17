package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.models.dto.PhoneOwnerRequest;
import com.brightforth.wallet.models.dto.PhoneOwnerResponse;
import com.brightforth.wallet.services.PhoneOwnerService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** B2C Hakikisha: confirm who a phone number belongs to before using it. The name check shown beside every M-Pesa number box. */
@RestController
@RequestMapping("/api/v1/wallet/phone-owner")
@RequiredArgsConstructor
public class PhoneOwnerController {

    private final PhoneOwnerService phoneOwnerService;

    @PostMapping("/check")
    public ResponseEntity<ApiResponse<PhoneOwnerResponse>> check(
            @Valid @RequestBody PhoneOwnerRequest body, Authentication auth, HttpServletRequest request) {
        Object claim = request.getAttribute("userId");
        String who = claim instanceof String s && !s.isBlank() ? s : auth.getName();
        try {
            PhoneOwnerResponse result = phoneOwnerService.check(who, body);
            return ResponseEntity.ok(result.isFound()
                    ? ApiResponse.success(result.getMessage(), result)
                    : ApiResponse.error(result.getMessage(), result));
        } catch (PhoneOwnerService.TooManyChecksException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(ApiResponse.error(e.getMessage()));
        }
    }
}
