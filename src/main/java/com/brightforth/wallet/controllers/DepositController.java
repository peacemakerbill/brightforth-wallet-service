package com.brightforth.wallet.controllers;

import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.WalletProfile;
import com.brightforth.wallet.services.CallbackLog;
import com.brightforth.wallet.services.Deposits;
import com.brightforth.wallet.services.Profiles;
import com.brightforth.wallet.utils.Json;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.util.Map;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Deposits by STK push: the customer gets a prompt on their phone and enters their PIN. */
@RestController
public class DepositController {
    public record StkRequest(@Pattern(regexp = "254[17]\\d{8}", message = "must look like 2547XXXXXXXX") String phone,
                             @Min(1) @Max(250000) long shillings) {}

    private final Deposits deposits;
    private final Profiles profiles;
    private final MongoTemplate mongo;
    private final Mpesa cfg;
    private final CallbackLog log;

    public DepositController(Deposits deposits, Profiles profiles, MongoTemplate mongo, Mpesa cfg, CallbackLog log) {
        this.deposits = deposits;
        this.profiles = profiles;
        this.mongo = mongo;
        this.cfg = cfg;
        this.log = log;
    }

    /** The first path is current. The second is kept so apps built earlier keep working. */
    @PostMapping({"/api/v1/wallet/deposits/stk", "/api/v1/wallet/deposits/mpesa"})
    public Deposit start(Principal me, @Valid @RequestBody StkRequest req) {
        String phone = req.phone();
        if (phone == null) {
            WalletProfile p = profiles.ensure(me.getName());
            phone = p == null ? null : p.phone;
            if (phone == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Add a phone number to your profile, or send one with the request");
        }
        return deposits.start(me.getName(), phone, req.shillings());
    }

    @GetMapping("/api/v1/wallet/deposits/{id}")
    public Deposit check(Principal me, @PathVariable String id) {
        Deposit d = mongo.findById(id, Deposit.class);
        if (d == null || !d.userId.equals(me.getName())) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Deposit not found");
        return deposits.settle(d, null);
    }

    /**
     * The callback body is only a hint that something happened. Whether money arrived is decided by asking Safaricom, so a
     * forged callback cannot credit a wallet. The first path is current, the second is the old one.
     */
    @PostMapping({"/webhooks/stk/{secret}", "/webhooks/mpesa/{secret}"})
    public Map<String, Object> callback(@PathVariable String secret, @RequestBody Map<String, Object> body) {
        if (!cfg.secretMatches(secret)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        String checkout = Json.text(body, "Body", "stkCallback", "CheckoutRequestID");
        boolean known = false;
        if (checkout != null) {
            Deposit d = deposits.byCheckout(checkout);
            if (d != null) {
                known = true;
                deposits.settle(d, receipt(body));
            }
        }
        log.record("STK", known, checkout == null ? "No checkout id" : (known ? "Deposit found" : "Unknown deposit"), body.toString());
        return Map.of("ResultCode", 0, "ResultDesc", "Accepted");
    }

    private static String receipt(Map<String, Object> body) {
        Object items = Json.at(body, "Body", "stkCallback", "CallbackMetadata", "Item");
        for (Object item : Json.list(items)) {
            if (item instanceof Map<?, ?> m && "MpesaReceiptNumber".equals(m.get("Name")) && m.get("Value") != null) return m.get("Value").toString();
        }
        return null;
    }
}
