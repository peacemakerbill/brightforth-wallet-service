package com.brightforth.wallet.services;

import com.brightforth.wallet.clients.Daraja;
import com.brightforth.wallet.models.Deposit;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/** Deposits started with an STK push. Safaricom is always asked for the result, so a forged callback cannot credit a wallet. */
@Service
public class Deposits {
    // Result codes that definitely mean no money was taken: insufficient funds, cancelled, unreachable, wrong PIN.
    private static final Set<String> FINAL_FAILURES = Set.of("1", "1032", "1037", "2001");
    private static final long GIVE_UP_MILLIS = 24L * 3_600_000L;

    private final Daraja daraja;
    private final Ledger ledger;
    private final MongoTemplate mongo;

    public Deposits(Daraja daraja, Ledger ledger, MongoTemplate mongo) {
        this.daraja = daraja;
        this.ledger = ledger;
        this.mongo = mongo;
    }

    public Deposit start(String userId, String phone, long shillings) {
        Deposit d = new Deposit();
        d.checkoutId = daraja.stkPush(phone, shillings);
        d.userId = userId;
        d.phone = phone;
        d.amount = shillings * 100;
        d.status = "PENDING";
        d.createdAt = new Date();
        return mongo.insert(d);
    }

    /** Asks Safaricom what happened to a pending deposit and credits the wallet if the customer paid. */
    public Deposit settle(Deposit d, String receipt) {
        if (!"PENDING".equals(d.status)) return d;
        String code = daraja.query(d.checkoutId);
        d.checks++;
        d.checkedAt = new Date();
        if ("0".equals(code)) {
            ledger.move("deposit:" + d.checkoutId, "MPESA_DEPOSIT", "external:mpesa-in", "user:" + d.userId, d.amount);
            d.status = "COMPLETED";
            if (receipt != null) d.receipt = receipt;
        } else if (code != null && FINAL_FAILURES.contains(code)) {
            d.status = "FAILED";
        } else if (d.createdAt != null && System.currentTimeMillis() - d.createdAt.getTime() > GIVE_UP_MILLIS) {
            // Safaricom never gave an answer. No money was credited, and a late payment can still be recovered from the paybill report.
            d.status = "EXPIRED";
        }
        mongo.save(d);
        return d;
    }

    public Deposit byCheckout(String checkoutId) {
        return mongo.findOne(Query.query(Criteria.where("checkoutId").is(checkoutId)), Deposit.class);
    }

    /** Looks at deposits that are still pending, so a customer who closed the app still gets their money. */
    public int sweep() {
        Date olderThan = new Date(System.currentTimeMillis() - 45_000L);
        List<Deposit> pending = mongo.find(Query.query(Criteria.where("status").is("PENDING").and("createdAt").lte(olderThan)
                .orOperator(Criteria.where("checkedAt").is(null), Criteria.where("checkedAt").lte(new Date(System.currentTimeMillis() - 60_000L)))).limit(50), Deposit.class);
        int n = 0;
        for (Deposit d : pending) {
            if (d.createdAt == null) {
                mongo.updateFirst(Query.query(Criteria.where("_id").is(d.id)), Update.update("createdAt", new Date()), Deposit.class);
                continue;
            }
            try {
                settle(d, null);
                n++;
            } catch (RuntimeException ignored) {
                // Tried again on the next pass.
            }
        }
        return n;
    }
}
