package com.brightforth.wallet.controllers;

import com.brightforth.wallet.clients.Daraja;
import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.models.C2bReceipt;
import com.brightforth.wallet.models.CallbackEvent;
import com.brightforth.wallet.models.MpesaOperation;
import com.brightforth.wallet.models.enums.OperationStatus;
import com.brightforth.wallet.models.enums.OperationType;
import com.brightforth.wallet.services.CallbackLog;
import com.brightforth.wallet.services.Paybill;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.security.Principal;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Finance tools for the M-Pesa side: registering the paybill addresses, asking Safaricom for the balance or the state of a
 * payment, handling payments that matched no wallet, and recovering payments from a pull report. Finance and admin staff only.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class MpesaAdminController {
    public record Simulate(@Min(1) @Max(250000) long shillings, @Pattern(regexp = "254[17]\\d{8}") String phone, @NotBlank String account) {}
    public record Lookup(@NotBlank String transactionId) {}
    public record Assign(@NotBlank String userId) {}
    public record GiveBack(@NotBlank @jakarta.validation.constraints.Size(min = 10, max = 300) String reason) {}
    public record Period(@NotBlank String from, @NotBlank String to, @Min(0) int offset) {}

    private final Daraja daraja;
    private final Mpesa cfg;
    private final Paybill paybill;
    private final MongoTemplate mongo;
    private final CallbackLog events;

    public MpesaAdminController(Daraja daraja, Mpesa cfg, Paybill paybill, MongoTemplate mongo, CallbackLog events) {
        this.daraja = daraja;
        this.cfg = cfg;
        this.paybill = paybill;
        this.mongo = mongo;
        this.events = events;
    }

    /** What is configured, without any secret. */
    @GetMapping("/mpesa/status")
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("environment", cfg.production() ? "production" : "sandbox");
        m.put("paybill", cfg.paybill);
        m.put("stkConfigured", cfg.stkConfigured());
        m.put("callbacksReady", cfg.callbacksReady());
        m.put("initiatorConfigured", cfg.initiatorConfigured());
        m.put("automaticPayouts", cfg.b2cEnabled && cfg.initiatorConfigured());
        m.put("nameCheck", cfg.nameCheck);
        m.put("ipAllowlist", !cfg.allowedIps.isEmpty());
        m.put("publicBase", cfg.publicBase());
        return m;
    }

    @PostMapping("/mpesa/register-c2b")
    public Daraja.Registered registerC2b() {
        if (!cfg.callbacksReady()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "Set MPESA_CALLBACK_SECRET (16 characters or more) and MPESA_PUBLIC_URL or MPESA_CALLBACK_URL first");
        }
        return daraja.registerC2b(cfg.c2bResponseType);
    }

    /** Sandbox only. Makes Safaricom act as a customer paying the paybill. */
    @PostMapping("/mpesa/simulate-c2b")
    public Map<String, Object> simulate(@Valid @RequestBody Simulate req) {
        if (cfg.production()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return Map.of("message", daraja.simulateC2b(req.shillings(), req.phone(), req.account()));
    }

    @PostMapping("/mpesa/balance")
    public MpesaOperation balance(Principal me) {
        return ask(OperationType.ACCOUNT_BALANCE, null, me.getName(), daraja.accountBalance());
    }

    @PostMapping("/mpesa/transaction-status")
    public MpesaOperation transactionStatus(Principal me, @Valid @RequestBody Lookup req) {
        return ask(OperationType.TRANSACTION_STATUS, req.transactionId(), me.getName(), daraja.transactionStatus(req.transactionId().trim(), "Status check"));
    }

    private MpesaOperation ask(OperationType type, String transactionId, String by, Daraja.Ack ack) {
        MpesaOperation op = new MpesaOperation();
        op.type = type;
        op.transactionId = transactionId;
        op.requestedBy = by;
        op.createdAt = new Date();
        op.updatedAt = op.createdAt;
        if (ack.accepted()) {
            op.status = OperationStatus.PENDING;
            op.conversationId = ack.conversationId();
            op.originatorId = ack.originatorId();
        } else {
            op.status = ack.definite() ? OperationStatus.FAILED : OperationStatus.TIMED_OUT;
            op.resultDesc = ack.message();
        }
        return mongo.insert(op);
    }

    @GetMapping("/mpesa/operations")
    public List<MpesaOperation> operations() {
        return mongo.find(new Query().with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(100), MpesaOperation.class);
    }

    @GetMapping("/mpesa/operations/{id}")
    public MpesaOperation operation(@PathVariable String id) {
        MpesaOperation op = mongo.findById(id, MpesaOperation.class);
        if (op == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Operation not found");
        return op;
    }

    @GetMapping("/mpesa/callbacks")
    public List<CallbackEvent> callbacks(@RequestParam(required = false) String kind) {
        return events.recent(kind);
    }

    // ------------------------------------------------------------------- pull

    @PostMapping("/mpesa/pull/register")
    public Daraja.Registered registerPull() {
        return daraja.registerPull();
    }

    /** Asks Safaricom for the payments in a period, in Nairobi time, and records any that were never confirmed to us. */
    @PostMapping("/mpesa/pull")
    public Map<String, Object> pull(@Valid @RequestBody Period req) {
        LocalDateTime from;
        LocalDateTime to;
        try {
            from = LocalDateTime.parse(req.from());
            to = LocalDateTime.parse(req.to());
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dates look like 2026-12-01T00:00:00");
        }
        if (!to.isAfter(from) || to.isAfter(from.plusDays(7))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ask for at most 7 days at a time, and end after the start");
        }
        Daraja.Pulled pulled = daraja.pull(from, to, req.offset());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", pulled.ok());
        out.put("message", pulled.message());
        out.put("rows", pulled.rows().size());
        out.putAll(paybill.recover(pulled.rows()));
        return out;
    }

    // --------------------------------------------------------------- receipts

    @GetMapping("/c2b/receipts")
    public List<C2bReceipt> receipts(@RequestParam(required = false) String status) {
        return paybill.list(status);
    }

    @PostMapping("/c2b/receipts/{id}/assign")
    public C2bReceipt assign(Principal me, @PathVariable String id, @Valid @RequestBody Assign req) {
        return paybill.assignTo(id, req.userId(), me.getName());
    }

    @PostMapping("/c2b/receipts/{id}/return")
    public C2bReceipt giveBack(Principal me, @PathVariable String id, @Valid @RequestBody GiveBack req) {
        return paybill.giveBack(id, me.getName(), req.reason());
    }

    @PostMapping("/c2b/receipts/{id}/reversal")
    public C2bReceipt reverseAgain(@PathVariable String id) {
        return paybill.askReversal(id);
    }
}
