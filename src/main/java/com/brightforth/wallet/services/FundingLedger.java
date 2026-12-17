package com.brightforth.wallet.services;

import com.brightforth.wallet.clients.AuthServiceClient;
import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.Currency;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.models.enums.TransactionType;
import com.brightforth.wallet.repositories.WalletRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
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
 * Moves money for the funding service: a sponsor's wallet into a campaign's escrow, escrow out to a creator or back to the
 * sponsor, and escrow to the creditor. Wallets are the ordinary USD wallets; escrow and creditor balances are held here, in
 * whole cents. Every posting has a unique key, so asking twice moves the money once, and a key can be cancelled before it was
 * ever applied. The wallet change, the escrow change and the journal entry are written in one MongoDB transaction.
 */
@Service
public class FundingLedger {
    private static final Logger log = LoggerFactory.getLogger(FundingLedger.class);
    private static final String ESCROW = "funding_accounts";
    private static final String JOURNAL = "funding_journal";
    private static final String CANCELLED = "CANCELLED";

    private final MongoTemplate mongo;
    private final WalletRepository wallets;
    private final AuthServiceClient auth;
    private final TransactionTemplate tx;

    public FundingLedger(MongoTemplate mongo, MongoDatabaseFactory factory, WalletRepository wallets, AuthServiceClient auth) {
        this.mongo = mongo;
        this.wallets = wallets;
        this.auth = auth;
        this.tx = new TransactionTemplate(new MongoTransactionManager(factory));
        // A collection must exist before it is written inside a transaction.
        for (String c : List.of(ESCROW, JOURNAL)) {
            if (!mongo.collectionExists(c)) mongo.createCollection(c);
        }
    }

    /** One side of a posting: a user's wallet, or a named escrow or creditor account. */
    public record Side(String userId, String account) {
        public static Side user(String userId) { return new Side(userId, null); }
        public static Side account(String name) { return new Side(null, name); }
    }

    public static BigDecimal usd(long cents) {
        return BigDecimal.valueOf(cents, 2);
    }

    public void move(String key, String type, Side from, Side to, long cents, String note) {
        if (cents <= 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive");
        // Someone being paid may never have opened a wallet. Open it first, outside the transaction.
        if (to.userId() != null) ensureWallet(to.userId());
        String fingerprint = type + "|" + from + "|" + to + "|" + cents;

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
                tx.executeWithoutResult(status -> {
                    mongo.insert(new Document("_id", key).append("type", type).append("fingerprint", fingerprint)
                            .append("cents", cents).append("at", Instant.now()), JOURNAL);
                    take(from, cents, key, type, note);
                    give(to, cents, key, type, note);
                });
                return;
            } catch (DataAccessException | TransactionException e) {
                // Another request won a race or the commit result is unknown. Loop: the journal lookup decides.
                if (attempt >= 6) throw e;
                pause(attempt, e);
            }
        }
    }

    /**
     * Decides, once and for all, whether the posting with this key happened. True if it did. If it did not, the key is
     * taken by an empty cancelled entry so a request still on its way can never move money. The journal's unique id makes
     * the two outcomes exclusive.
     */
    public boolean settle(String key) {
        for (int attempt = 1; ; attempt++) {
            try {
                Document done = mongo.findById(key, Document.class, JOURNAL);
                if (done != null) return !CANCELLED.equals(done.getString("type"));
                mongo.insert(new Document("_id", key).append("type", CANCELLED).append("fingerprint", CANCELLED)
                        .append("at", Instant.now()), JOURNAL);
                return false;
            } catch (DataAccessException e) {
                if (attempt >= 6) throw e;
                pause(attempt, e);
            }
        }
    }

    public long balance(String account) {
        Document d = mongo.findById(account, Document.class, ESCROW);
        return d == null ? 0L : ((Number) d.get("cents")).longValue();
    }

    private void take(Side from, long cents, String key, String type, String note) {
        if (from.userId() == null) {
            Query q = Query.query(Criteria.where("_id").is(from.account()).and("cents").gte(cents));
            if (mongo.updateFirst(q, new Update().inc("cents", -cents), ESCROW).getModifiedCount() != 1) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Insufficient balance");
            }
            return;
        }
        Wallet w = wallets.findByUserId(from.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Insufficient balance"));
        if (w.isFrozen()) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This wallet is frozen");
        BigDecimal amount = usd(cents);
        if (w.getBalance().compareTo(amount) < 0) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "Insufficient balance");
        swap(w, w.getBalance().subtract(amount));
        record(w, TransactionType.PAYMENT, amount, key, note);
    }

    private void give(Side to, long cents, String key, String type, String note) {
        if (to.userId() == null) {
            mongo.upsert(Query.query(Criteria.where("_id").is(to.account())), new Update().inc("cents", cents), ESCROW);
            return;
        }
        Wallet w = wallets.findByUserId(to.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "The receiving wallet does not exist"));
        BigDecimal amount = usd(cents);
        swap(w, w.getBalance().add(amount));
        record(w, "REFUND".equals(type) ? TransactionType.REFUND : TransactionType.TRANSFER, amount, key, note);
    }

    /**
     * Sets the balance only if nobody changed it since it was read. Anyone else writing the wallet at the same moment makes
     * this fail, and the whole posting is tried again from the journal.
     */
    private void swap(Wallet w, BigDecimal next) {
        Query q = Query.query(Criteria.where("_id").is(w.getId()).and("balance").is(w.getBalance()));
        Update u = new Update().set("balance", next).set("updatedAt", LocalDateTime.now());
        if (mongo.updateFirst(q, u, Wallet.class).getModifiedCount() != 1) {
            throw new OptimisticLockingFailureException("The wallet changed while it was being updated");
        }
    }

    private void record(Wallet w, TransactionType type, BigDecimal amount, String key, String note) {
        Transaction t = new Transaction();
        t.setUserId(w.getUserId());
        t.setWalletId(w.getId());
        t.setType(type);
        t.setStatus(TransactionStatus.COMPLETED);
        t.setAmount(amount);
        t.setCurrency(Currency.USD);
        t.setReference(key);
        t.setDescription(note);
        t.setCreatedAt(LocalDateTime.now());
        mongo.insert(t);
    }

    /** Opens the wallet of someone who is about to be paid, using the email the auth service holds for them. */
    private void ensureWallet(String userId) {
        if (wallets.findByUserId(userId).isPresent()) return;
        Optional<Map<String, Object>> card = auth.contact(userId);
        String email = card.map(c -> c.get("email")).map(Object::toString).orElse(null);
        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "The receiving user does not exist");
        }
        Wallet w = new Wallet();
        w.setUserId(userId);
        w.setAccountNumber(email);
        w.setBalance(BigDecimal.ZERO);
        w.setCurrency(Currency.USD);
        try {
            wallets.save(w);
            log.info("Opened a wallet for user {} so a payment could arrive", userId);
        } catch (DataAccessException e) {
            if (wallets.findByUserId(userId).isEmpty()) throw e;
        }
    }

    private static void pause(int attempt, RuntimeException e) {
        try {
            Thread.sleep(40L * attempt);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw e;
        }
    }
}
