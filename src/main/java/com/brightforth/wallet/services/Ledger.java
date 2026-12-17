package com.brightforth.wallet.services;

import com.mongodb.client.result.UpdateResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Double entry ledger. This is the only class that changes a balance.
 * Every posting has a unique key: posting the same key twice moves the money once.
 * Amounts are KES cents. Accounts starting with "external:" are the outside world and may go negative.
 */
@Service
public class Ledger {
    private static final String ACCOUNTS = "accounts";
    private static final String JOURNAL = "journal";
    private static final String CANCELLED = "CANCELLED";

    public record Line(String account, long delta) {}

    private final MongoTemplate mongo;
    private final TransactionTemplate tx;

    public Ledger(MongoTemplate mongo, MongoDatabaseFactory factory) {
        this.mongo = mongo;
        this.tx = new TransactionTemplate(new MongoTransactionManager(factory));
        // Collections must exist before they are written to inside a transaction.
        for (String c : List.of(ACCOUNTS, JOURNAL)) {
            if (!mongo.collectionExists(c)) mongo.createCollection(c);
        }
    }

    public void post(String key, String type, List<Line> lines) {
        long sum = 0;
        for (Line l : lines) sum = Math.addExact(sum, l.delta());
        if (lines.isEmpty() || sum != 0) throw new IllegalArgumentException("Unbalanced posting: " + key);
        String fingerprint = type + lines;

        for (int attempt = 1; ; attempt++) {
            Document done = mongo.findById(key, Document.class, JOURNAL);
            if (done != null) {
                if (CANCELLED.equals(done.getString("type"))) {
                    throw new ResponseStatusException(HttpStatus.GONE, "This transaction was cancelled");
                }
                if (!fingerprint.equals(done.getString("fingerprint"))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "This key was already used for a different transaction");
                }
                return;
            }
            try {
                tx.executeWithoutResult(status -> apply(key, type, fingerprint, lines));
                return;
            } catch (DataAccessException | TransactionException e) {
                // Another request won a race, or the commit result is unknown. Loop: the journal lookup decides.
                if (attempt >= 6) throw e;
                try {
                    Thread.sleep(40L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /**
     * Decides, once and for all, whether the posting with this key happened. Returns true if it did. If it did not, the
     * key is taken by an empty CANCELLED entry, so a request with this key that is still on its way can never move money.
     * The journal's unique id makes the two outcomes exclusive.
     */
    public boolean settle(String key) {
        for (int attempt = 1; ; attempt++) {
            try {
                Document done = mongo.findById(key, Document.class, JOURNAL);
                if (done != null) return !CANCELLED.equals(done.getString("type"));
                mongo.insert(new Document("_id", key).append("type", CANCELLED).append("fingerprint", CANCELLED)
                        .append("lines", List.of()).append("at", Instant.now()), JOURNAL);
                return false;
            } catch (DataAccessException e) {
                // A posting with this key committed first, or is committing now. Loop: the journal lookup decides.
                if (attempt >= 6) throw e;
                try {
                    Thread.sleep(40L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private void apply(String key, String type, String fingerprint, List<Line> lines) {
        mongo.insert(new Document("_id", key).append("type", type).append("fingerprint", fingerprint)
                .append("lines", lines.stream().map(l -> new Document("account", l.account()).append("delta", l.delta())).toList())
                .append("at", Instant.now()), JOURNAL);
        for (Line l : lines) {
            Update inc = new Update().inc("balance", l.delta());
            if (l.delta() < 0 && !l.account().startsWith("external:")) {
                UpdateResult r = mongo.updateFirst(
                        Query.query(Criteria.where("_id").is(l.account()).and("balance").gte(-l.delta())), inc, ACCOUNTS);
                if (r.getModifiedCount() != 1) {
                    throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Insufficient balance");
                }
            } else {
                mongo.upsert(Query.query(Criteria.where("_id").is(l.account())), inc, ACCOUNTS);
            }
        }
    }

    public void move(String key, String type, String from, String to, long amount) {
        if (amount <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive");
        post(key, type, List.of(new Line(from, -amount), new Line(to, amount)));
    }

    public long balance(String account) {
        Document d = mongo.findById(account, Document.class, ACCOUNTS);
        return d == null ? 0L : ((Number) d.get("balance")).longValue();
    }

    public List<Map<String, Object>> history(String account) {
        Query q = Query.query(Criteria.where("lines.account").is(account)).limit(100);
        q.with(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "at"));
        q.fields().include("type", "lines", "at");
        return mongo.find(q, Document.class, JOURNAL).stream().<Map<String, Object>>map(d -> d).toList();
    }

    /** Totals by kind of account (user, escrow, suspense and so on), and whether the whole ledger adds up to zero. */
    public Map<String, Object> report() {
        List<Document> pipeline = List.of(new Document("$group", new Document("_id",
                new Document("$arrayElemAt", List.of(new Document("$split", List.of("$_id", ":")), 0)))
                .append("total", new Document("$sum", "$balance")).append("accounts", new Document("$sum", 1))));
        java.util.Map<String, Object> groups = new java.util.TreeMap<>();
        long sum = 0;
        for (Document d : mongo.getCollection(ACCOUNTS).aggregate(pipeline)) {
            long total = ((Number) d.get("total")).longValue();
            sum += total;
            groups.put(String.valueOf(d.get("_id")), Map.of("balance", total, "accounts", ((Number) d.get("accounts")).longValue()));
        }
        return Map.of("currency", "KES", "unit", "cents", "groups", groups, "balanced", sum == 0, "difference", sum);
    }

    /** Every account whose name starts with {@code prefix}, such as "system:" or "suspense:". */
    public Map<String, Long> accountsWith(String prefix) {
        java.util.Map<String, Long> out = new java.util.TreeMap<>();
        Query q = Query.query(Criteria.where("_id").regex("^" + java.util.regex.Pattern.quote(prefix)));
        for (Document d : mongo.find(q, Document.class, ACCOUNTS)) out.put(String.valueOf(d.get("_id")), ((Number) d.get("balance")).longValue());
        return out;
    }
}
