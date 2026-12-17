package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.Withdrawal;
import com.brightforth.wallet.services.Ledger;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.util.List;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * A withdrawal reserves the money immediately. An admin sends it on M-Pesa and records the receipt.
 * Automated B2C is deliberately left for later.
 */
@RestController
public class WithdrawalController {
    private static final String PENDING = "system:payout-pending";

    public record NewWithdrawal(@Pattern(regexp = "254[17]\\d{8}", message = "must look like 2547XXXXXXXX") String phone,
                                @Min(100) long amount) {}
    public record Paid(@NotBlank String receipt) {}

    private final Ledger ledger;
    private final MongoTemplate mongo;

    private final java.security.PublicKey confirmKey;

    public WithdrawalController(Ledger ledger, MongoTemplate mongo,
                                @org.springframework.beans.factory.annotation.Value("${jwt.public-key}") String publicKey) {
        this.ledger = ledger; this.mongo = mongo;
        this.confirmKey = com.brightforth.wallet.config.JwtKeys.publicKey(publicKey);
    }

    /** Money leaving the platform needs proof that the owner just re-entered their password. */
    private void requireConfirmation(String userId, String token) {
        if (token != null) {
            try {
                io.jsonwebtoken.Claims c = io.jsonwebtoken.Jwts.parser().verifyWith(confirmKey).build().parseSignedClaims(token).getPayload();
                if ("confirm".equals(c.get("purpose", String.class)) && userId.equals(c.getSubject())) return;
            } catch (RuntimeException ignored) {
                // Falls through to the refusal below.
            }
        }
        throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, "Confirm your password to continue");
    }

    @PostMapping("/api/v1/wallet/withdrawals")
    public Withdrawal create(Principal me, @RequestHeader("Idempotency-Key") String key,
                             @RequestHeader(value = "X-Confirm-Token", required = false) String proof,
                             @Valid @RequestBody NewWithdrawal req) {
        requireConfirmation(me.getName(), proof);
        String id = me.getName() + ":" + key;
        Withdrawal w = new Withdrawal();
        w.id = id; w.userId = me.getName(); w.phone = req.phone(); w.amount = req.amount(); w.status = "NEW";
        try {
            mongo.insert(w);
        } catch (DuplicateKeyException e) {
            w = mongo.findById(id, Withdrawal.class);
            if (w == null || w.amount != req.amount() || !w.phone.equals(req.phone())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This Idempotency-Key was used for a different withdrawal");
            }
            if (!"NEW".equals(w.status)) return w;
        }
        try {
            ledger.move("withdrawal:" + id, "WITHDRAWAL_HOLD", "user:" + w.userId, PENDING, w.amount);
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().value() == 422) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("NEW")), Update.update("status", "FAILED"), Withdrawal.class);
            }
            throw e;
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("NEW")), Update.update("status", "REQUESTED"), Withdrawal.class);
        return mongo.findById(id, Withdrawal.class);
    }

    @GetMapping("/api/v1/admin/withdrawals")
    public List<Withdrawal> open() {
        return mongo.find(Query.query(Criteria.where("status").in("REQUESTED", "PAYING", "FAILING")).limit(200), Withdrawal.class);
    }

    @PostMapping("/api/v1/admin/withdrawals/{id}/paid")
    public Withdrawal paid(@PathVariable String id, @Valid @RequestBody Paid req) {
        Withdrawal w = claim(id, "PAYING");
        ledger.move("withdrawal-paid:" + id, "WITHDRAWAL_PAID", PENDING, "external:mpesa-out", w.amount);
        w.status = "PAID"; w.receipt = req.receipt();
        return mongo.save(w);
    }

    @PostMapping("/api/v1/admin/withdrawals/{id}/failed")
    public Withdrawal failed(@PathVariable String id) {
        Withdrawal w = claim(id, "FAILING");
        ledger.move("withdrawal-failed:" + id, "WITHDRAWAL_RETURNED", PENDING, "user:" + w.userId, w.amount);
        w.status = "FAILED";
        return mongo.save(w);
    }

    /** Atomically claims the outcome, so "paid" and "failed" can never both happen. Retrying the same outcome is allowed. */
    private Withdrawal claim(String id, String state) {
        Withdrawal w = mongo.findAndModify(Query.query(Criteria.where("_id").is(id).and("status").in("REQUESTED", state)),
                Update.update("status", state), FindAndModifyOptions.options().returnNew(true), Withdrawal.class);
        if (w == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Withdrawal is not open for this action");
        return w;
    }
}
