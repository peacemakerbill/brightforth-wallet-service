package com.brightforth.wallet.controllers;

import com.brightforth.wallet.services.Ledger;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class WalletController {
    public record Transfer(@NotBlank String key, @NotBlank String campaignId, String userId,
                           String destination, @Min(1) long amount) {}
    public record Settle(@NotBlank String key) {}
    public record TopUp(@Min(1) long amount, @NotBlank String key) {}
    public record Reference(@NotBlank String reference, @Min(1) long amount) {}

    private final Ledger ledger;
    private final boolean devTopUp;

    public WalletController(Ledger ledger, @Value("${wallet.dev-topup}") boolean devTopUp) {
        this.ledger = ledger; this.devTopUp = devTopUp;
    }

    @GetMapping("/api/v1/wallet")
    public Map<String, Object> mine(Principal me) {
        return Map.of("currency", "KES", "balance", ledger.balance("user:" + me.getName()));
    }

    @GetMapping("/api/v1/wallet/history")
    public List<Map<String, Object>> history(Principal me) {
        return ledger.history("user:" + me.getName());
    }

    /** Fake money for local development. Off unless WALLET_DEV_TOPUP=true. */
    @PostMapping("/api/v1/wallet/dev/topup")
    public Map<String, Object> topUp(Principal me, @Valid @RequestBody TopUp req) {
        if (!devTopUp) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        ledger.move("dev:" + me.getName() + ":" + req.key(), "DEV_TOPUP", "external:dev", "user:" + me.getName(), req.amount());
        return mine(me);
    }

    @PostMapping("/internal/ledger/contribute")
    public void contribute(@Valid @RequestBody Transfer t) {
        ledger.move(t.key(), "CONTRIBUTION", "user:" + t.userId(), "escrow:" + t.campaignId(), t.amount());
    }

    /** Says whether a contribution was taken from the sponsor. If it was not, it is cancelled so it never will be. */
    @PostMapping("/internal/ledger/settle")
    public Map<String, Object> settle(@Valid @RequestBody Settle s) {
        if (!s.key().startsWith("contribution:")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only a contribution can be settled");
        }
        return Map.of("applied", ledger.settle(s.key()));
    }

    @PostMapping("/internal/ledger/release")
    public void release(@Valid @RequestBody Transfer t) {
        String to = t.destination();
        if (to == null || !(to.startsWith("user:") || to.equals("creditor:" + t.campaignId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid destination");
        }
        ledger.move(t.key(), "MILESTONE_RELEASE", "escrow:" + t.campaignId(), to, t.amount());
    }

    @PostMapping("/internal/ledger/refund")
    public void refund(@Valid @RequestBody Transfer t) {
        ledger.move(t.key(), "REFUND", "escrow:" + t.campaignId(), "user:" + t.userId(), t.amount());
    }

    @PostMapping("/api/v1/admin/creditor-payouts/{campaignId}")
    public Map<String, Object> creditorPaid(@PathVariable String campaignId, @Valid @RequestBody Reference req) {
        ledger.move("creditor:" + campaignId + ":" + req.reference(), "CREDITOR_PAID", "creditor:" + campaignId, "external:creditor", req.amount());
        return Map.of("remaining", ledger.balance("creditor:" + campaignId));
    }
}
