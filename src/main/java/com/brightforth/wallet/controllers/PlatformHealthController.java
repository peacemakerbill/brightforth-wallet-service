package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.dto.ApiResponse;
import com.brightforth.wallet.services.LedgerCheckService;
import com.brightforth.wallet.services.ProviderStatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** How the providers are doing, and whether every balance is explained by its transactions. */
@RestController
@RequestMapping("/api/v1/admin/finance")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
@RequiredArgsConstructor
public class PlatformHealthController {

    private final ProviderStatsService stats;
    private final LedgerCheckService ledger;

    /** The last 7 days by default. Up to 90. */
    @GetMapping("/provider-stats")
    public ResponseEntity<ApiResponse<List<ProviderStatsService.Row>>> providerStats(@RequestParam(defaultValue = "7") int days) {
        return ResponseEntity.ok(ApiResponse.success("Provider statistics retrieved", stats.stats(days)));
    }

    /** The result of the last check, or no data when none has run since the service started. */
    @GetMapping("/ledger-check")
    public ResponseEntity<ApiResponse<LedgerCheckService.Result>> lastLedgerCheck() {
        return ResponseEntity.ok(ApiResponse.success("Last ledger check", ledger.last().orElse(null)));
    }

    /** Runs the check now. It only reads. */
    @PostMapping("/ledger-check/run")
    public ResponseEntity<ApiResponse<LedgerCheckService.Result>> runLedgerCheck() {
        return ResponseEntity.ok(ApiResponse.success("Ledger check finished", ledger.run()));
    }
}
