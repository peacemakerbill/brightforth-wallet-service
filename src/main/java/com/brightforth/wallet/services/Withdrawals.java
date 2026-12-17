package com.brightforth.wallet.services;

import com.brightforth.wallet.clients.Daraja;
import com.brightforth.wallet.config.Mpesa;
import com.brightforth.wallet.models.Withdrawal;
import com.brightforth.wallet.models.WalletProfile;
import com.brightforth.wallet.utils.MaskedNameMatcher;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Withdrawals. The money is held the moment a withdrawal is requested, so it cannot be spent twice. It then leaves in one of
 * two ways: staff pay it by hand, or, when automatic payouts are on, Safaricom pays it and reports back.
 *
 * <p>The outcome of every withdrawal is claimed atomically, so it is paid or failed, never both. A payout that may have been
 * sent but was not confirmed is never failed automatically: it waits as UNCONFIRMED until a person has checked M-Pesa.
 */
@Service
public class Withdrawals {
    private static final Logger log = LoggerFactory.getLogger(Withdrawals.class);
    public static final String PENDING = "system:payout-pending";

    private final Ledger ledger;
    private final MongoTemplate mongo;
    private final Mpesa cfg;
    private final Daraja daraja;
    private final Profiles profiles;
    private final Map<String, Deque<Long>> nameChecks = new ConcurrentHashMap<>();

    public Withdrawals(Ledger ledger, MongoTemplate mongo, Mpesa cfg, Daraja daraja, Profiles profiles) {
        this.ledger = ledger;
        this.mongo = mongo;
        this.cfg = cfg;
        this.daraja = daraja;
        this.profiles = profiles;
    }

    public boolean automatic() {
        return cfg.b2cEnabled && cfg.initiatorConfigured();
    }

    // ------------------------------------------------------------------ request

    public Withdrawal create(String userId, String key, String phone, long amount) {
        String id = userId + ":" + key;
        Withdrawal existing = mongo.findById(id, Withdrawal.class);
        if (existing != null) return resume(existing, phone, amount);

        if (profiles.frozen(userId)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This wallet is frozen. Contact support");
        if (automatic()) {
            if (amount % 100 != 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Withdraw a whole number of shillings");
            if (amount < cfg.b2cMinShillings * 100 || amount > cfg.b2cMaxShillings * 100) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                        "A withdrawal must be between KES " + cfg.b2cMinShillings + " and KES " + cfg.b2cMaxShillings);
            }
        }
        if (cfg.nameCheck) checkOwner(userId, phone);

        Withdrawal w = new Withdrawal();
        w.id = id;
        w.userId = userId;
        w.phone = phone;
        w.amount = amount;
        w.status = "NEW";
        w.createdAt = new Date();
        w.updatedAt = w.createdAt;
        try {
            mongo.insert(w);
        } catch (DuplicateKeyException e) {
            return resume(mongo.findById(id, Withdrawal.class), phone, amount);
        }
        return hold(w);
    }

    /** The same request again: either it carries on from where it stopped, or the key was reused for something else. */
    private Withdrawal resume(Withdrawal w, String phone, long amount) {
        if (w == null || w.amount != amount || !w.phone.equals(phone)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This Idempotency-Key was used for a different withdrawal");
        }
        return "NEW".equals(w.status) ? hold(w) : w;
    }

    private Withdrawal hold(Withdrawal w) {
        try {
            ledger.move("withdrawal:" + w.id, "WITHDRAWAL_HOLD", "user:" + w.userId, PENDING, w.amount);
        } catch (ResponseStatusException e) {
            if (e.getStatusCode().value() == 422) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(w.id).and("status").is("NEW")), stamp("FAILED"), Withdrawal.class);
            }
            throw e;
        }
        mongo.updateFirst(Query.query(Criteria.where("_id").is(w.id).and("status").is("NEW")), stamp("REQUESTED"), Withdrawal.class);
        if (automatic()) pay(w.id);
        return mongo.findById(w.id, Withdrawal.class);
    }

    private static Update stamp(String status) {
        return new Update().set("status", status).set("updatedAt", new Date());
    }

    /** Safaricom shows only part of the registered name, so this checks that the name on the account fits what is shown. */
    private void checkOwner(String userId, String phone) {
        Deque<Long> recent = nameChecks.computeIfAbsent(userId, k -> new ArrayDeque<>());
        long now = System.currentTimeMillis();
        synchronized (recent) {
            while (!recent.isEmpty() && now - recent.peekFirst() > 3_600_000L) recent.pollFirst();
            if (recent.size() >= cfg.nameChecksPerHour) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many withdrawal attempts. Try again later");
            }
            recent.addLast(now);
        }
        WalletProfile me = profiles.ensure(userId);
        if (me == null || me.name == null || me.name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Add your full name to your profile before withdrawing");
        }
        Daraja.Owner owner = daraja.phoneOwner(phone);
        if (!owner.found()) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, owner.message());
        if (!MaskedNameMatcher.fits(me.name, owner.first(), owner.middle(), owner.last())) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "The name registered on this M-Pesa number does not match your account name");
        }
    }

    // ------------------------------------------------------- automatic payouts

    /** Sends a held withdrawal to Safaricom. Only one caller can ever send a given withdrawal. */
    public void pay(String id) {
        String originator = UUID.randomUUID().toString();
        Withdrawal w = mongo.findAndModify(Query.query(Criteria.where("_id").is(id).and("status").is("REQUESTED")),
                new Update().set("status", "SENDING").set("originatorId", originator).set("updatedAt", new Date()),
                FindAndModifyOptions.options().returnNew(true), Withdrawal.class);
        if (w == null) return;
        Daraja.Ack ack;
        try {
            ack = daraja.b2c(originator, w.phone, w.amount / 100, "Brightforth withdrawal");
        } catch (ResponseStatusException e) {
            // Nothing was sent: the token or the credential failed first. Put it back so it is tried again.
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("SENDING")),
                    new Update().set("status", "REQUESTED").set("resultDesc", e.getReason()).unset("originatorId").set("updatedAt", new Date()), Withdrawal.class);
            return;
        } catch (RuntimeException e) {
            ack = new Daraja.Ack(false, false, null, originator, "The payout request could not be sent");
        }
        if (ack.accepted()) {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("SENDING")),
                    new Update().set("status", "SENT").set("conversationId", ack.conversationId()).set("updatedAt", new Date()), Withdrawal.class);
        } else if (ack.definite()) {
            // Safaricom looked at it and said no, so no money moved.
            fail(id, "SENDING", ack.message());
        } else {
            mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("SENDING")),
                    new Update().set("status", "UNCONFIRMED").set("resultDesc", ack.message()).set("updatedAt", new Date()), Withdrawal.class);
        }
    }

    /** Safaricom's result for a payout. A late result also settles a withdrawal that was marked UNCONFIRMED. */
    public void result(String originatorId, String conversationId, String resultCode, String desc, String receipt) {
        Withdrawal w = find(originatorId, conversationId);
        if (w == null) {
            log.warn("A payout result arrived for an unknown withdrawal");
            return;
        }
        if ("0".equals(resultCode)) {
            complete(w.id, receipt, desc);
        } else {
            fail(w.id, null, desc == null ? "The payout failed" : desc);
        }
    }

    /** Safaricom gave up waiting. The payout may still go through, so it is not failed. */
    public void timedOut(String originatorId, String conversationId) {
        Withdrawal w = find(originatorId, conversationId);
        if (w == null) return;
        mongo.updateFirst(Query.query(Criteria.where("_id").is(w.id).and("status").in("SENDING", "SENT")),
                new Update().set("status", "UNCONFIRMED").set("resultDesc", "Safaricom timed out. Check the payout in the M-Pesa portal").set("updatedAt", new Date()), Withdrawal.class);
    }

    private Withdrawal find(String originatorId, String conversationId) {
        Withdrawal w = null;
        if (originatorId != null && !originatorId.isBlank()) w = mongo.findOne(Query.query(Criteria.where("originatorId").is(originatorId)), Withdrawal.class);
        if (w == null && conversationId != null && !conversationId.isBlank()) w = mongo.findOne(Query.query(Criteria.where("conversationId").is(conversationId)), Withdrawal.class);
        return w;
    }

    // ----------------------------------------------------------------- outcomes

    private static final String[] OPEN = {"REQUESTED", "SENDING", "SENT", "UNCONFIRMED"};

    /** Claims "paid" and finishes it. {@code from} limits where the claim may come from, or null for any open state. */
    public Withdrawal complete(String id, String receipt, String desc) {
        Withdrawal w = claim(id, "PAYING", new String[] {"REQUESTED", "SENDING", "SENT", "UNCONFIRMED"}, new Update().set("receipt", receipt));
        ledger.move("withdrawal-paid:" + id, "WITHDRAWAL_PAID", PENDING, "external:mpesa-out", w.amount);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("PAYING")),
                new Update().set("status", "PAID").set("receipt", receipt != null ? receipt : w.receipt).set("resultDesc", desc).set("updatedAt", new Date()), Withdrawal.class);
        return mongo.findById(id, Withdrawal.class);
    }

    /** Claims "failed", returns the held money and finishes it. */
    public Withdrawal fail(String id, String from, String desc) {
        String[] states = from == null ? OPEN : new String[] {from};
        Withdrawal w = claim(id, "FAILING", states, new Update().set("resultDesc", desc));
        ledger.move("withdrawal-failed:" + id, "WITHDRAWAL_RETURNED", PENDING, "user:" + w.userId, w.amount);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("FAILING")),
                new Update().set("status", "FAILED").set("updatedAt", new Date()), Withdrawal.class);
        return mongo.findById(id, Withdrawal.class);
    }

    /**
     * Staff outcomes. They may act on a withdrawal waiting for a person and on an UNCONFIRMED one, but never on one that is
     * still with Safaricom, because Safaricom may yet pay it.
     */
    public Withdrawal staffPaid(String id, String receipt) {
        return completeFrom(id, receipt, new String[] {"REQUESTED", "UNCONFIRMED"});
    }

    public Withdrawal staffFailed(String id) {
        return failFrom(id, new String[] {"REQUESTED", "UNCONFIRMED"}, "Marked failed by staff");
    }

    private Withdrawal completeFrom(String id, String receipt, String[] states) {
        Withdrawal w = claim(id, "PAYING", states, new Update().set("receipt", receipt));
        ledger.move("withdrawal-paid:" + id, "WITHDRAWAL_PAID", PENDING, "external:mpesa-out", w.amount);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("PAYING")),
                new Update().set("status", "PAID").set("updatedAt", new Date()), Withdrawal.class);
        return mongo.findById(id, Withdrawal.class);
    }

    private Withdrawal failFrom(String id, String[] states, String desc) {
        Withdrawal w = claim(id, "FAILING", states, new Update().set("resultDesc", desc));
        ledger.move("withdrawal-failed:" + id, "WITHDRAWAL_RETURNED", PENDING, "user:" + w.userId, w.amount);
        mongo.updateFirst(Query.query(Criteria.where("_id").is(id).and("status").is("FAILING")),
                new Update().set("status", "FAILED").set("updatedAt", new Date()), Withdrawal.class);
        return mongo.findById(id, Withdrawal.class);
    }

    /** Atomically takes the outcome. Asking again for the outcome already taken is allowed, so an interrupted one can be finished. */
    private Withdrawal claim(String id, String target, String[] from, Update extra) {
        String[] states = new String[from.length + 1];
        System.arraycopy(from, 0, states, 0, from.length);
        states[from.length] = target;
        Update u = extra.set("status", target).set("updatedAt", new Date());
        Withdrawal w = mongo.findAndModify(Query.query(Criteria.where("_id").is(id).and("status").in((Object[]) states)),
                u, FindAndModifyOptions.options().returnNew(true), Withdrawal.class);
        if (w == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "Withdrawal is not open for this action");
        return w;
    }

    public List<Withdrawal> mine(String userId) {
        Query q = Query.query(Criteria.where("userId").is(userId)).limit(50);
        q.with(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"));
        return mongo.find(q, Withdrawal.class);
    }

    public List<Withdrawal> open() {
        return mongo.find(Query.query(Criteria.where("status").in("REQUESTED", "UNCONFIRMED", "SENDING", "SENT", "PAYING", "FAILING")).limit(200), Withdrawal.class);
    }

    // ------------------------------------------------------------------ sweeper

    public int sweep() {
        long now = System.currentTimeMillis();
        int n = 0;
        if (automatic()) {
            for (Withdrawal w : mongo.find(Query.query(Criteria.where("status").is("REQUESTED").and("updatedAt").lte(new Date(now - 30_000L))).limit(20), Withdrawal.class)) {
                try {
                    pay(w.id);
                    n++;
                } catch (RuntimeException e) {
                    log.warn("Payout {} was not sent yet: {}", w.id, e.getClass().getSimpleName());
                }
            }
        }
        // Whoever was sending when the service stopped does not know if Safaricom received it.
        n += (int) mongo.updateMulti(Query.query(Criteria.where("status").is("SENDING").and("updatedAt").lte(new Date(now - 120_000L))),
                new Update().set("status", "UNCONFIRMED").set("resultDesc", "The payout request was interrupted. Check it in the M-Pesa portal").set("updatedAt", new Date()), Withdrawal.class).getModifiedCount();
        n += (int) mongo.updateMulti(Query.query(Criteria.where("status").is("SENT").and("updatedAt").lte(new Date(now - 900_000L))),
                new Update().set("status", "UNCONFIRMED").set("resultDesc", "No result from Safaricom after 15 minutes. Check it in the M-Pesa portal").set("updatedAt", new Date()), Withdrawal.class).getModifiedCount();
        // An outcome that was claimed but not finished: finish it with the same ledger key.
        for (Withdrawal w : mongo.find(Query.query(Criteria.where("status").in("PAYING", "FAILING").and("updatedAt").lte(new Date(now - 120_000L))).limit(20), Withdrawal.class)) {
            try {
                if ("PAYING".equals(w.status)) complete(w.id, w.receipt, w.resultDesc);
                else fail(w.id, "FAILING", w.resultDesc == null ? "Failed" : w.resultDesc);
                n++;
            } catch (RuntimeException e) {
                log.warn("Withdrawal {} could not be finished yet: {}", w.id, e.getClass().getSimpleName());
            }
        }
        return n;
    }
}
