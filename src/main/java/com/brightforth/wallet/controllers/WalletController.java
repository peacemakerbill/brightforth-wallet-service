package com.brightforth.wallet.controllers;

import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.models.WalletProfile;
import com.brightforth.wallet.services.Ledger;
import com.brightforth.wallet.services.Profiles;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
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
    private final Profiles profiles;
    private final MongoTemplate mongo;
    private final Mpesa cfg;
    private final boolean devTopUp;

    public WalletController(Ledger ledger, Profiles profiles, MongoTemplate mongo, Mpesa cfg,
                            @Value("${wallet.dev-topup}") boolean devTopUp) {
        this.ledger = ledger; this.profiles = profiles; this.mongo = mongo; this.cfg = cfg; this.devTopUp = devTopUp;
    }

    /**
     * The balance, and how to pay in by hand: the paybill number, with the account number being the owner's phone number.
     * Opening the wallet is what makes it receive paybill payments.
     */
    @GetMapping("/api/v1/wallet")
    public Map<String, Object> mine(Principal me) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("currency", "KES");
        out.put("balance", ledger.balance("user:" + me.getName()));
        WalletProfile p = profiles.ensure(me.getName());
        if (p != null) {
            out.put("frozen", p.frozen || p.blocked);
            if (p.phone != null) {
                out.put("paybill", cfg.paybill);
                out.put("accountNumber", p.phone);
                out.put("accountName", p.name);
            }
        }
        return out;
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
        if (profiles.frozen(t.userId())) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This wallet is frozen");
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

    /**
     * The wallets that can receive paybill payments, for the Hakikisha service. A frozen or blocked wallet is listed as frozen, so
     * the name lookup refuses it and Safaricom never takes the payment.
     */
    @GetMapping("/internal/accounts")
    public Map<String, Object> accounts(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "200") int size) {
        int s = Math.max(1, Math.min(size, 500));
        Query all = Query.query(Criteria.where("phone").ne(null).and("name").nin(null, ""));
        long total = mongo.count(all, WalletProfile.class);
        Query q = Query.of(all).with(PageRequest.of(Math.max(page, 0), s, Sort.by("_id")));
        List<Map<String, Object>> rows = mongo.find(q, WalletProfile.class).stream().<Map<String, Object>>map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", p.userId);
            m.put("accountNumber", p.phone);
            m.put("fullName", p.name);
            m.put("frozen", p.frozen || p.blocked);
            return m;
        }).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("content", rows);
        out.put("page", Math.max(page, 0));
        out.put("totalPages", (int) Math.ceil(total / (double) s));
        return out;
    }
}
