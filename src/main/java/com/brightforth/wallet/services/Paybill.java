package com.brightforth.wallet.services;

import com.brightforth.wallet.clients.Daraja;
import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.models.C2bReceipt;
import com.brightforth.wallet.models.MpesaOperation;
import com.brightforth.wallet.models.WalletProfile;
import com.brightforth.wallet.models.enums.OperationStatus;
import com.brightforth.wallet.models.enums.OperationType;
import com.brightforth.wallet.models.enums.ReceiptStatus;
import com.brightforth.wallet.utils.Money;
import com.brightforth.wallet.utils.PhoneNumbers;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Payments customers make to the paybill by hand, with their phone number as the account number.
 *
 * <p>The order never changes. A payment is written down first. Then it is put in the suspense account, which is the money
 * Safaricom has told us about. Then it is moved to a wallet. Each step is idempotent and can be repeated, so a crash between
 * two steps loses nothing. A payment that matches no wallet stays in suspense where staff can see it.
 */
@Service
public class Paybill {
    private static final Logger log = LoggerFactory.getLogger(Paybill.class);
    public static final String SUSPENSE = "suspense:c2b";
    private static final long MIN_CENTS = 100;
    private static final long MAX_CENTS = 25_000_000;

    /** What to tell Safaricom when it asks whether to accept a payment. */
    public record Verdict(boolean accept, String code, String reason) {
        static Verdict yes() {
            return new Verdict(true, "0", "Accepted");
        }

        static Verdict no(String code, String reason) {
            return new Verdict(false, code, reason);
        }
    }

    private final MongoTemplate mongo;
    private final Ledger ledger;
    private final Profiles profiles;
    private final Mpesa cfg;
    private final Daraja daraja;

    public Paybill(MongoTemplate mongo, Ledger ledger, Profiles profiles, Mpesa cfg, Daraja daraja) {
        this.mongo = mongo;
        this.ledger = ledger;
        this.profiles = profiles;
        this.cfg = cfg;
        this.daraja = daraja;
    }

    // -------------------------------------------------------------- validation

    /** Safaricom asks before it takes the money. Anything doubtful is refused, because a refused payment costs the customer nothing. */
    public Verdict validate(Map<String, Object> body) {
        if (!cfg.paybill.equals(text(body, "BusinessShortCode"))) return Verdict.no("C2B00015", "Wrong paybill");
        Long cents = Money.cents(text(body, "TransAmount"));
        if (cents == null || cents < MIN_CENTS || cents > MAX_CENTS) return Verdict.no("C2B00013", "Invalid amount");
        String phone = PhoneNumbers.normalize(text(body, "BillRefNumber"));
        if (phone == null) return Verdict.no("C2B00012", "Invalid account number");
        WalletProfile p = profiles.byPhone(phone);
        if (p == null) return Verdict.no("C2B00012", "Invalid account number");
        if (!p.canReceive()) return Verdict.no("C2B00016", "This account cannot receive payments right now");
        return Verdict.yes();
    }

    // ------------------------------------------------------------------ receipt

    /**
     * Writes the payment down and starts moving it. Throws only when it could not be written down. A payment Safaricom reports
     * twice is the same payment.
     *
     * @return the receipt id, or null when the body has no transaction id
     */
    public String receive(Map<String, Object> body, String source) {
        String id = text(body, "TransID");
        if (id == null || id.isBlank()) return null;
        Long cents = Money.cents(text(body, "TransAmount"));
        if (cents == null) {
            log.warn("A paybill payment {} has an amount that could not be read", id);
            cents = 0L;
        }
        C2bReceipt r = new C2bReceipt();
        r.id = id.trim();
        r.billRef = text(body, "BillRefNumber");
        r.amount = cents;
        r.msisdn = text(body, "MSISDN");
        r.payer = ((text(body, "FirstName") == null ? "" : text(body, "FirstName")) + " "
                + (text(body, "MiddleName") == null ? "" : text(body, "MiddleName")) + " "
                + (text(body, "LastName") == null ? "" : text(body, "LastName"))).trim().replaceAll("\\s+", " ");
        r.shortcode = text(body, "BusinessShortCode");
        r.source = source;
        r.status = ReceiptStatus.RECEIVED;
        r.receivedAt = new Date();
        r.nextAttemptAt = new Date();
        try {
            mongo.insert(r);
        } catch (DuplicateKeyException e) {
            return r.id;
        }
        try {
            process(r.id);
        } catch (RuntimeException e) {
            // The sweeper picks it up. The payment is already safe.
            log.warn("Payment {} was written down and will be finished by the sweeper: {}", r.id, e.getClass().getSimpleName());
        }
        return r.id;
    }

    /** Moves a payment as far as it can go. Safe to call at any time, any number of times. */
    public void process(String id) {
        C2bReceipt r = mongo.findById(id, C2bReceipt.class);
        if (r == null) return;
        if (r.status == ReceiptStatus.RECEIVED) {
            if (r.amount <= 0) {
                hold(r, "The amount could not be read. Check the payment on the M-Pesa portal");
                return;
            }
            ledger.move("c2b:" + id, "C2B_RECEIVED", "external:mpesa-in", SUSPENSE, r.amount);
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is(ReceiptStatus.RECEIVED.name())),
                    Update.update("status", ReceiptStatus.IN_SUSPENSE.name()), C2bReceipt.class);
            r = mongo.findById(id, C2bReceipt.class);
        }
        if (r != null && r.status == ReceiptStatus.IN_SUSPENSE && !"RETURN".equals(r.outcome)) assign(r);
    }

    private void hold(C2bReceipt r, String reason) {
        mongo.updateFirst(Query.query(Criteria.where("_id").is(r.id)),
                new Update().set("reason", reason).set("nextAttemptAt", new Date(System.currentTimeMillis() + 3_600_000L)), C2bReceipt.class);
    }

    /** Finds the wallet for the account number and moves the money there. Otherwise leaves it in suspense for later. */
    private void assign(C2bReceipt r) {
        String userId = r.userId;
        if (userId == null) {
            WalletProfile p = profiles.byPhone(PhoneNumbers.normalize(r.billRef));
            if (p == null) {
                later(r, "No wallet has the account number " + (r.billRef == null ? "(empty)" : r.billRef));
                return;
            }
            if (!p.canReceive()) {
                later(r, "The wallet cannot receive payments right now");
                return;
            }
            userId = p.userId;
        }
        credit(r.id, userId, null);
    }

    private void later(C2bReceipt r, String reason) {
        long wait = Math.min(300_000L * (r.attempts + 1L), 6 * 3_600_000L);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(r.id)),
                new Update().set("reason", reason).inc("attempts", 1).set("nextAttemptAt", new Date(System.currentTimeMillis() + wait)), C2bReceipt.class);
    }

    /** Moves a payment from suspense to a wallet. The choice is made once: a payment that is being returned cannot be credited. */
    private void credit(String id, String userId, String by) {
        C2bReceipt claimed = mongo.findAndModify(
                Query.query(Criteria.where("_id").is(id).and("status").is(ReceiptStatus.IN_SUSPENSE.name())
                        .orOperator(Criteria.where("outcome").is(null), Criteria.where("outcome").is("CREDIT"))),
                new Update().set("outcome", "CREDIT").set("userId", userId).set("handledBy", by),
                FindAndModifyOptions.options().returnNew(true), C2bReceipt.class);
        if (claimed == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment is not waiting in suspense, or it is being returned");
        if (!userId.equals(claimed.userId)) throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment is already being credited to another wallet");
        ledger.move("c2b-assign:" + id, "C2B_DEPOSIT", SUSPENSE, "user:" + userId, claimed.amount);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is(ReceiptStatus.IN_SUSPENSE.name())),
                new Update().set("status", ReceiptStatus.CREDITED.name()).set("creditedAt", new Date()).unset("reason"), C2bReceipt.class);
    }

    /** Staff credit a payment that matched nothing to the wallet it belongs to. */
    public C2bReceipt assignTo(String id, String userId, String by) {
        if (mongo.findById(id, C2bReceipt.class) == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        WalletProfile p = profiles.ensure(userId);
        if (p == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No wallet for this user");
        credit(id, userId, by);
        return mongo.findById(id, C2bReceipt.class);
    }

    /** Staff send a payment back to the customer. The money leaves the books now and Safaricom is asked to reverse it. */
    public C2bReceipt giveBack(String id, String by, String reason) {
        C2bReceipt claimed = mongo.findAndModify(
                Query.query(Criteria.where("_id").is(id).and("status").in(ReceiptStatus.IN_SUSPENSE.name(), ReceiptStatus.RETURN_REQUESTED.name())
                        .orOperator(Criteria.where("outcome").is(null), Criteria.where("outcome").is("RETURN"))),
                new Update().set("outcome", "RETURN").set("handledBy", by).set("note", reason),
                FindAndModifyOptions.options().returnNew(true), C2bReceipt.class);
        if (claimed == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment is not waiting in suspense, or it was already credited");
        ledger.move("c2b-return:" + id, "C2B_RETURNED", SUSPENSE, "external:mpesa-out", claimed.amount);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is(ReceiptStatus.IN_SUSPENSE.name())),
                Update.update("status", ReceiptStatus.RETURN_REQUESTED.name()), C2bReceipt.class);
        askReversal(id);
        return mongo.findById(id, C2bReceipt.class);
    }

    /** Asks Safaricom to reverse a payment that is being returned. Can be repeated if the first request was refused. */
    public C2bReceipt askReversal(String id) {
        C2bReceipt r = mongo.findById(id, C2bReceipt.class);
        if (r == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        if (r.status != ReceiptStatus.RETURN_REQUESTED) throw new ResponseStatusException(HttpStatus.CONFLICT, "This payment is not being returned");
        if (r.amount % 100 != 0) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), Update.update("note", "Safaricom reverses whole shillings only. Return this one from the M-Pesa portal"), C2bReceipt.class);
            return mongo.findById(id, C2bReceipt.class);
        }
        MpesaOperation op = new MpesaOperation();
        op.type = OperationType.REVERSAL;
        op.status = OperationStatus.PENDING;
        op.originatorId = UUID.randomUUID().toString();
        op.receiptId = id;
        op.transactionId = id;
        op.amount = r.amount;
        op.requestedBy = r.handledBy;
        op.createdAt = new Date();
        op.updatedAt = op.createdAt;
        mongo.insert(op);
        Daraja.Ack ack = daraja.reversal(id, r.amount / 100, "Returned to customer");
        Update u = new Update().set("updatedAt", new Date());
        if (ack.accepted()) {
            u.set("conversationId", ack.conversationId()).set("originatorId", ack.originatorId() == null ? op.originatorId : ack.originatorId());
            mongo.updateFirst(Query.query(Criteria.where("_id").is(op.id)), u, MpesaOperation.class);
        } else {
            u.set("status", ack.definite() ? OperationStatus.FAILED.name() : OperationStatus.TIMED_OUT.name()).set("resultDesc", ack.message());
            mongo.updateFirst(Query.query(Criteria.where("_id").is(op.id)), u, MpesaOperation.class);
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id)), Update.update("note", "Safaricom did not take the reversal: " + ack.message()), C2bReceipt.class);
        }
        return mongo.findById(id, C2bReceipt.class);
    }

    /** Called when Safaricom reports the outcome of a reversal. */
    public void reversalDone(String receiptId, boolean success, String message) {
        if (receiptId == null) return;
        if (success) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(receiptId).and("status").is(ReceiptStatus.RETURN_REQUESTED.name())),
                    new Update().set("status", ReceiptStatus.RETURNED.name()).unset("note"), C2bReceipt.class);
        } else {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(receiptId)),
                    Update.update("note", "Safaricom could not reverse it: " + message), C2bReceipt.class);
        }
    }

    // ----------------------------------------------------------------- sweeper

    /** Finishes payments that were written down but not moved, and retries matching for payments in suspense. */
    public int sweep() {
        Date now = new Date();
        List<C2bReceipt> due = mongo.find(Query.query(Criteria.where("nextAttemptAt").lte(now)
                .and("status").in(ReceiptStatus.RECEIVED.name(), ReceiptStatus.IN_SUSPENSE.name())).limit(100), C2bReceipt.class);
        int done = 0;
        for (C2bReceipt r : due) {
            try {
                if (r.status == ReceiptStatus.RECEIVED) {
                    // If this try fails, the next one is half a minute away.
                    mongo.updateFirst(Query.query(Criteria.where("_id").is(r.id)),
                            new Update().inc("attempts", 1).set("nextAttemptAt", new Date(now.getTime() + 30_000L)), C2bReceipt.class);
                }
                process(r.id);
                done++;
            } catch (RuntimeException e) {
                log.warn("Payment {} could not be finished yet: {}", r.id, e.getClass().getSimpleName());
            }
        }
        return done;
    }

    /**
     * Takes payments from a Safaricom pull report. Ones already known are skipped, so running a report twice is harmless. This is
     * how a payment whose confirmation never reached us is recovered.
     *
     * @return how many rows were looked at and how many were new
     */
    public Map<String, Integer> recover(List<Map<String, Object>> rows) {
        int seen = 0;
        int added = 0;
        for (Map<String, Object> row : rows) {
            String type = text(row, "transactiontype");
            String lower = type == null ? "" : type.toLowerCase();
            if (!(lower.contains("pay-bill-debit") || lower.contains("buy-goods-debit") || lower.contains("c2b"))) continue;
            String id = text(row, "transactionId");
            if (id == null || id.isBlank()) continue;
            seen++;
            if (mongo.exists(Query.query(Criteria.where("_id").is(id.trim())), C2bReceipt.class)) continue;
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("TransID", id);
            body.put("TransAmount", text(row, "amount"));
            body.put("BillRefNumber", text(row, "billreference"));
            body.put("MSISDN", text(row, "msisdn"));
            body.put("BusinessShortCode", cfg.paybill);
            receive(body, "PULL");
            added++;
        }
        return Map.of("seen", seen, "added", added);
    }

    public List<C2bReceipt> list(String status) {
        Query q = new Query().with(Sort.by(Sort.Direction.DESC, "receivedAt")).limit(200);
        if (status != null && !status.isBlank()) {
            try {
                q.addCriteria(Criteria.where("status").is(ReceiptStatus.valueOf(status.toUpperCase()).name()));
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status");
            }
        }
        return mongo.find(q, C2bReceipt.class);
    }

    private static String text(Map<String, Object> m, String key) {
        Object v = m == null ? null : m.get(key);
        return v == null ? null : String.valueOf(v).trim();
    }
}
