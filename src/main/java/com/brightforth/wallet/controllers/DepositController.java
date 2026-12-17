package com.brightforth.wallet.controllers;

import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.services.Ledger;
import com.brightforth.wallet.clients.Daraja;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Principal;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class DepositController {
    // Result codes that definitely mean no money was taken: insufficient funds, cancelled, unreachable, wrong PIN.
    private static final Set<String> FINAL_FAILURES = Set.of("1", "1032", "1037", "2001");

    public record StkRequest(@Pattern(regexp = "254[17]\\d{8}", message = "must look like 2547XXXXXXXX") String phone,
                             @Min(1) @Max(250000) long shillings) {}

    private final Daraja daraja;
    private final Ledger ledger;
    private final MongoTemplate mongo;
    private final byte[] callbackSecret;

    public DepositController(Daraja daraja, Ledger ledger, MongoTemplate mongo,
                             @Value("${mpesa.callback-secret}") String callbackSecret) {
        this.daraja = daraja; this.ledger = ledger; this.mongo = mongo;
        this.callbackSecret = callbackSecret.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/api/v1/wallet/deposits/mpesa")
    public Deposit start(Principal me, @Valid @RequestBody StkRequest req) {
        Deposit d = new Deposit();
        d.checkoutId = daraja.stkPush(req.phone(), req.shillings());
        d.userId = me.getName();
        d.amount = req.shillings() * 100;
        d.status = "PENDING";
        return mongo.insert(d);
    }

    @GetMapping("/api/v1/wallet/deposits/{id}")
    public Deposit check(Principal me, @PathVariable String id) {
        Deposit d = mongo.findById(id, Deposit.class);
        if (d == null || !d.userId.equals(me.getName())) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Deposit not found");
        return settle(d);
    }

    /**
     * The callback body is treated only as a hint that something happened. Whether money arrived is decided
     * by asking Safaricom, so a forged callback cannot credit a wallet.
     */
    @PostMapping("/webhooks/mpesa/{secret}")
    public Map<String, Object> callback(@PathVariable String secret, @RequestBody Map<String, Object> body) {
        if (callbackSecret.length < 16 || !MessageDigest.isEqual(callbackSecret, secret.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (body.get("Body") instanceof Map<?, ?> b && b.get("stkCallback") instanceof Map<?, ?> cb
                && cb.get("CheckoutRequestID") != null) {
            Deposit d = mongo.findOne(Query.query(Criteria.where("checkoutId").is(cb.get("CheckoutRequestID").toString())), Deposit.class);
            if (d != null) settle(d);
        }
        return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
    }

    private Deposit settle(Deposit d) {
        if (!"PENDING".equals(d.status)) return d;
        String code = daraja.query(d.checkoutId);
        if ("0".equals(code)) {
            ledger.move("deposit:" + d.checkoutId, "MPESA_DEPOSIT", "external:mpesa-in", "user:" + d.userId, d.amount);
            d.status = "COMPLETED";
            mongo.save(d);
        } else if (code != null && FINAL_FAILURES.contains(code)) {
            d.status = "FAILED";
            mongo.save(d);
        }
        return d;
    }
}
