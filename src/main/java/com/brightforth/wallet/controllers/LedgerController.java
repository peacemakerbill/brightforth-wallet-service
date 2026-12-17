package com.brightforth.wallet.controllers;

import com.brightforth.wallet.services.FundingLedger;
import com.brightforth.wallet.services.FundingLedger.Side;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * What the funding service calls to move money for a campaign. Amounts are US cents. Everything under /internal needs the
 * shared service key; the creditor payout is for staff.
 */
@RestController
public class LedgerController {
    public record Transfer(@NotBlank String key, @NotBlank String campaignId, String userId, @Min(1) long amount, String destination) {}
    public record Settle(@NotBlank String key) {}
    public record Reference(@NotBlank String reference, @Min(1) long amount) {}

    private final FundingLedger ledger;

    public LedgerController(FundingLedger ledger) {
        this.ledger = ledger;
    }

    @PostMapping("/internal/ledger/contribute")
    public void contribute(@Valid @RequestBody Transfer t) {
        if (t.userId() == null || t.userId().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        ledger.move(t.key(), "CONTRIBUTION", Side.user(t.userId()), Side.account("escrow:" + t.campaignId()), t.amount(),
                "Contribution to a campaign");
    }

    /** Says whether a contribution was taken from the sponsor. If it was not, it is cancelled so it never will be. */
    @PostMapping("/internal/ledger/settle")
    public Map<String, Object> settle(@Valid @RequestBody Settle s) {
        if (!s.key().startsWith("contribution:")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a contribution can be settled");
        return Map.of("applied", ledger.settle(s.key()));
    }

    @PostMapping("/internal/ledger/release")
    public void release(@Valid @RequestBody Transfer t) {
        String to = t.destination();
        if (to == null || !(to.startsWith("user:") || to.equals("creditor:" + t.campaignId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid destination");
        }
        Side dest = to.startsWith("user:") ? Side.user(to.substring(5)) : Side.account(to);
        ledger.move(t.key(), "MILESTONE_RELEASE", Side.account("escrow:" + t.campaignId()), dest, t.amount(), "Milestone payment from a campaign");
    }

    @PostMapping("/internal/ledger/refund")
    public void refund(@Valid @RequestBody Transfer t) {
        if (t.userId() == null || t.userId().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId is required");
        ledger.move(t.key(), "REFUND", Side.account("escrow:" + t.campaignId()), Side.user(t.userId()), t.amount(), "Refund from a campaign");
    }

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/api/v1/admin/creditor-payouts/{campaignId}")
    public Map<String, Object> creditorPaid(@PathVariable String campaignId, @Valid @RequestBody Reference req) {
        ledger.move("creditor:" + campaignId + ":" + req.reference(), "CREDITOR_PAID", Side.account("creditor:" + campaignId),
                Side.account("external:creditor"), req.amount(), "Paid to the creditor");
        return Map.of("remaining", ledger.balance("creditor:" + campaignId));
    }
}
