package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.Adjustment;
import com.brightforth.wallet.models.WalletProfile;
import com.brightforth.wallet.models.enums.AdjustmentDirection;
import com.brightforth.wallet.services.Ledger;
import com.brightforth.wallet.services.Profiles;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Admin tools for wallets: find one, freeze it, correct a balance with a reason on record. Administrators only. */
@RestController
@RequestMapping("/api/v1/admin")
public class WalletAdminController {
    public record Freeze(@NotBlank @Size(min = 10, max = 300) String reason) {}
    public record Adjust(@NotNull AdjustmentDirection direction, @Min(1) long shillings,
                         @NotBlank @Size(min = 10, max = 300) String reason, @NotBlank @Size(max = 80) String key) {}

    private final Profiles profiles;
    private final Ledger ledger;
    private final MongoTemplate mongo;
    private final long adjustmentMaxCents;

    public WalletAdminController(Profiles profiles, Ledger ledger, MongoTemplate mongo,
                                 @Value("${wallet.adjustment-max-shillings}") long adjustmentMaxShillings) {
        this.profiles = profiles;
        this.ledger = ledger;
        this.mongo = mongo;
        this.adjustmentMaxCents = adjustmentMaxShillings * 100;
    }

    @GetMapping("/wallets")
    public List<Map<String, Object>> search(@RequestParam(required = false) String q) {
        Query query = new Query().with(Sort.by(Sort.Direction.DESC, "updatedAt")).limit(50);
        if (q != null && !q.isBlank()) {
            String quoted = Pattern.quote(q.trim());
            query.addCriteria(new Criteria().orOperator(Criteria.where("_id").is(q.trim()),
                    Criteria.where("phone").regex(quoted), Criteria.where("name").regex(quoted, "i")));
        }
        return mongo.find(query, WalletProfile.class).stream().map(this::view).toList();
    }

    @GetMapping("/wallets/{userId}")
    public Map<String, Object> one(@PathVariable String userId) {
        WalletProfile p = profiles.ensure(userId);
        if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No wallet for this user");
        return view(p);
    }

    private Map<String, Object> view(WalletProfile p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userId", p.userId);
        m.put("name", p.name);
        m.put("accountNumber", p.phone);
        m.put("frozen", p.frozen);
        m.put("frozenReason", p.frozenReason);
        m.put("blocked", p.blocked);
        m.put("balance", ledger.balance("user:" + p.userId));
        return m;
    }

    @PostMapping("/wallets/{userId}/freeze")
    public Map<String, Object> freeze(Principal me, @PathVariable String userId, @Valid @RequestBody Freeze req) {
        profiles.freeze(userId, true, req.reason(), me.getName());
        return one(userId);
    }

    @PostMapping("/wallets/{userId}/unfreeze")
    public Map<String, Object> unfreeze(Principal me, @PathVariable String userId) {
        profiles.freeze(userId, false, null, me.getName());
        return one(userId);
    }

    /**
     * Credits or debits a wallet for a reason that is kept. The key makes it safe to send twice. Debits cannot take a balance
     * below zero, and there is a ceiling on one adjustment.
     */
    @PostMapping("/wallets/{userId}/adjust")
    public Adjustment adjust(Principal me, @PathVariable String userId, @Valid @RequestBody Adjust req) {
        long cents = Math.multiplyExact(req.shillings(), 100L);
        if (cents > adjustmentMaxCents) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "An adjustment can be at most KES " + adjustmentMaxCents / 100);
        if (profiles.ensure(userId) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No wallet for this user");
        String id = userId + ":" + req.key();
        Adjustment known = mongo.findById(id, Adjustment.class);
        if (known != null) {
            if (known.amount != cents || known.direction != req.direction()) throw new ResponseStatusException(HttpStatus.CONFLICT, "This key was already used for a different adjustment");
            return known;
        }
        String user = "user:" + userId;
        if (req.direction() == AdjustmentDirection.CREDIT) ledger.move("adjust:" + id, "ADJUSTMENT_CREDIT", "external:adjustment", user, cents);
        else ledger.move("adjust:" + id, "ADJUSTMENT_DEBIT", user, "external:adjustment", cents);
        long after = ledger.balance(user);
        Adjustment a = new Adjustment();
        a.id = id;
        a.userId = userId;
        a.direction = req.direction();
        a.amount = cents;
        a.reason = req.reason();
        a.performedBy = me.getName();
        a.balanceAfter = after;
        a.balanceBefore = req.direction() == AdjustmentDirection.CREDIT ? after - cents : after + cents;
        a.createdAt = new Date();
        try {
            return mongo.insert(a);
        } catch (DuplicateKeyException e) {
            return mongo.findById(id, Adjustment.class);
        }
    }

    @GetMapping("/wallets/{userId}/adjustments")
    public List<Adjustment> adjustments(@PathVariable String userId) {
        return mongo.find(Query.query(Criteria.where("userId").is(userId)).with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(100), Adjustment.class);
    }

    /** Totals by kind of account, the system accounts one by one, and whether the ledger adds up to zero. */
    @GetMapping("/ledger/report")
    public Map<String, Object> report() {
        Map<String, Object> out = new LinkedHashMap<>(ledger.report());
        Map<String, Long> system = new java.util.TreeMap<>(ledger.accountsWith("system:"));
        system.putAll(ledger.accountsWith("suspense:"));
        out.put("systemAccounts", system);
        return out;
    }
}
