package com.brightforth.wallet.controllers;

import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.models.MpesaOperation;
import com.brightforth.wallet.models.enums.OperationStatus;
import com.brightforth.wallet.models.enums.OperationType;
import com.brightforth.wallet.services.CallbackLog;
import com.brightforth.wallet.services.Paybill;
import com.brightforth.wallet.services.Withdrawals;
import com.brightforth.wallet.utils.Json;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * Where Safaricom calls us. These addresses carry a secret in the path, because Daraja callbacks are not signed, and none of them
 * contains the word "mpesa", which the sandbox refuses. A wrong secret, or a caller outside the optional IP allowlist, gets a 404.
 * A body is never trusted for money without a check of our own: payments are matched to a receipt id and written once.
 */
@RestController
@RequestMapping("/webhooks")
public class CallbackController {
    private static final Logger log = LoggerFactory.getLogger(CallbackController.class);

    private final Mpesa cfg;
    private final Paybill paybill;
    private final Withdrawals withdrawals;
    private final MongoTemplate mongo;
    private final CallbackLog events;

    public CallbackController(Mpesa cfg, Paybill paybill, Withdrawals withdrawals, MongoTemplate mongo, CallbackLog events) {
        this.cfg = cfg;
        this.paybill = paybill;
        this.withdrawals = withdrawals;
        this.mongo = mongo;
        this.events = events;
    }

    private void admit(String secret, HttpServletRequest req) {
        if (!cfg.secretMatches(secret) || !cfg.ipAllowed(req.getRemoteAddr(), req.getHeader("X-Forwarded-For"))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static Map<String, Object> reply(String code, String desc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ResultCode", code);
        m.put("ResultDesc", desc);
        return m;
    }

    // ------------------------------------------------------------------ paybill

    @PostMapping("/c2b/{secret}/validation")
    public Map<String, Object> validation(@PathVariable String secret, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        Paybill.Verdict v;
        try {
            v = paybill.validate(body);
        } catch (RuntimeException e) {
            // Failing closed costs the customer nothing, because the payment is refused before any money moves.
            v = new Paybill.Verdict(false, "C2B00016", "Try again shortly");
        }
        events.record("C2B_VALIDATION", v.accept(), v.accept() ? "Accepted" : v.reason(), body.toString());
        return reply(v.code(), v.reason());
    }

    @PostMapping("/c2b/{secret}/confirmation")
    public Map<String, Object> confirmation(@PathVariable String secret, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        String shortcode = body.get("BusinessShortCode") == null ? null : body.get("BusinessShortCode").toString();
        if (shortcode != null && !shortcode.equals(cfg.paybill)) {
            events.record("C2B_CONFIRMATION", false, "Payment for another shortcode ignored", body.toString());
            return reply("0", "Success");
        }
        // If the payment cannot be written down this throws, and Safaricom sees an error instead of a false success.
        String id = paybill.receive(body, "CONFIRMATION");
        events.record("C2B_CONFIRMATION", id != null, id == null ? "No transaction id" : "Receipt " + id, body.toString());
        return reply("0", "Success");
    }

    @PostMapping("/pull/{secret}")
    public Map<String, Object> pull(@PathVariable String secret, @RequestBody(required = false) Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        events.record("PULL", true, "Pull callback", String.valueOf(body));
        return reply("0", "Success");
    }

    // ------------------------------------------------------------------ payouts

    @PostMapping("/b2c/{secret}/result")
    public Map<String, Object> payoutResult(@PathVariable String secret, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        String code = Json.text(body, "Result", "ResultCode");
        String originator = Json.text(body, "Result", "OriginatorConversationID");
        String conversation = Json.text(body, "Result", "ConversationID");
        String desc = Json.text(body, "Result", "ResultDesc");
        String receipt = parameter(body, "TransactionReceipt");
        if (receipt == null) receipt = Json.text(body, "Result", "TransactionID");
        boolean ok = false;
        try {
            withdrawals.result(originator, conversation, code, desc, receipt);
            ok = true;
        } catch (ResponseStatusException e) {
            // For example a payout that staff already marked as failed. This needs a person: money may have left twice.
            log.error("A payout result could not be applied: {}", e.getReason());
        }
        events.record("B2C_RESULT", ok, "Code " + code, body.toString());
        return reply("0", "Accepted");
    }

    @PostMapping("/b2c/{secret}/timeout")
    public Map<String, Object> payoutTimeout(@PathVariable String secret, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        withdrawals.timedOut(Json.text(body, "Result", "OriginatorConversationID"), Json.text(body, "Result", "ConversationID"));
        events.record("B2C_TIMEOUT", false, "Timed out", body.toString());
        return reply("0", "Accepted");
    }

    // ------------------------------------------------------------ queries, reversals

    @PostMapping("/ops/{secret}/result")
    public Map<String, Object> opResult(@PathVariable String secret, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        String originator = Json.text(body, "Result", "OriginatorConversationID");
        String conversation = Json.text(body, "Result", "ConversationID");
        String code = Json.text(body, "Result", "ResultCode");
        String desc = Json.text(body, "Result", "ResultDesc");
        MpesaOperation op = find(originator, conversation);
        if (op != null) {
            boolean success = "0".equals(code);
            Map<String, Object> data = new LinkedHashMap<>();
            Object params = Json.at(body, "Result", "ResultParameters", "ResultParameter");
            for (Object p : Json.list(params)) {
                if (p instanceof Map<?, ?> m && m.get("Key") != null) data.put(String.valueOf(m.get("Key")), m.get("Value"));
            }
            mongo.updateFirst(Query.query(Criteria.where("_id").is(op.id)),
                    new Update().set("status", (success ? OperationStatus.SUCCESS : OperationStatus.FAILED).name())
                            .set("resultCode", code).set("resultDesc", desc).set("resultData", data).set("updatedAt", new Date()), MpesaOperation.class);
            if (op.type == OperationType.REVERSAL) paybill.reversalDone(op.receiptId, success, desc);
        }
        events.record("OPERATION_RESULT", op != null, "Code " + code, body.toString());
        return reply("0", "Accepted");
    }

    @PostMapping("/ops/{secret}/timeout")
    public Map<String, Object> opTimeout(@PathVariable String secret, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        admit(secret, req);
        MpesaOperation op = find(Json.text(body, "Result", "OriginatorConversationID"), Json.text(body, "Result", "ConversationID"));
        if (op != null) {
            mongo.findAndModify(Query.query(Criteria.where("_id").is(op.id).and("status").is(OperationStatus.PENDING.name())),
                    new Update().set("status", OperationStatus.TIMED_OUT.name()).set("updatedAt", new Date()),
                    FindAndModifyOptions.options().returnNew(true), MpesaOperation.class);
        }
        events.record("OPERATION_TIMEOUT", op != null, "Timed out", body.toString());
        return reply("0", "Accepted");
    }

    private MpesaOperation find(String originator, String conversation) {
        MpesaOperation op = null;
        if (conversation != null && !conversation.isBlank()) op = mongo.findOne(Query.query(Criteria.where("conversationId").is(conversation)), MpesaOperation.class);
        if (op == null && originator != null && !originator.isBlank()) op = mongo.findOne(Query.query(Criteria.where("originatorId").is(originator)), MpesaOperation.class);
        return op;
    }

    private static String parameter(Map<String, Object> body, String key) {
        for (Object p : Json.list(Json.at(body, "Result", "ResultParameters", "ResultParameter"))) {
            if (p instanceof Map<?, ?> m && key.equals(m.get("Key")) && m.get("Value") != null) return m.get("Value").toString();
        }
        return null;
    }
}
