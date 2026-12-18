package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.ProviderAvailabilityService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tells the app which payment providers work on this server, so it offers only those. */
@RestController
@RequestMapping("/api/v1/wallet/providers")
@RequiredArgsConstructor
public class ProviderController {

    private final ProviderAvailabilityService providers;

    @GetMapping
    public ResponseEntity<ApiResponse<ProviderAvailabilityService.Availability>> list() {
        return ResponseEntity.ok(ApiResponse.success("Payment providers", providers.current()));
    }
}
