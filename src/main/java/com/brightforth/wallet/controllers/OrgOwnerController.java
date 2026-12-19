package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.models.dto.OrgOwnerRequest;
import com.brightforth.wallet.models.dto.OrgOwnerResponse;
import com.brightforth.wallet.services.OrgOwnerService;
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

/** B2B Hakikisha: confirm which business a till or paybill number belongs to before saving or paying it. */
@RestController
@RequestMapping("/api/v1/wallet/org-owner")
@RequiredArgsConstructor
public class OrgOwnerController {

    private final OrgOwnerService orgOwnerService;

    @PostMapping("/check")
    public ResponseEntity<ApiResponse<OrgOwnerResponse>> check(
            @Valid @RequestBody OrgOwnerRequest body, Authentication auth, HttpServletRequest request) {
        Object claim = request.getAttribute("userId");
        String who = claim instanceof String s && !s.isBlank() ? s : auth.getName();
        try {
            OrgOwnerResponse result = orgOwnerService.check(who, body.getKind(), body.getNumber());
            return ResponseEntity.ok(result.isFound()
                    ? ApiResponse.success(result.getMessage(), result)
                    : ApiResponse.error(result.getMessage(), result));
        } catch (PhoneOwnerService.TooManyChecksException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(ApiResponse.error(e.getMessage()));
        }
    }
}
