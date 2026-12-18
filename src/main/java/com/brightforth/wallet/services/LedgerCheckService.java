package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.repositories.WalletRepository;
import com.brightforth.wallet.utils.TransactionMath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks that every wallet balance is explained by its finished transactions. A wallet starts at zero, so the balance
 * should equal the sum of what moved on it. It only reads, and it changes nothing. A difference means a balance was
 * changed without a matching transaction (or the other way round), or that an older record was stored differently, so
 * it is a thing to look at, not something the service tries to repair.
 *
 * It runs every night and whenever finance asks. The last result is kept so the alerts can mention it.
 */
@Slf4j
@Service
public class LedgerCheckService {

    private static final int PAGE = 2000;
    private static final int LISTED = 100;
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    private final MongoTemplate mongo;
    private final WalletRepository wallets;
    private volatile Result last;

    public LedgerCheckService(MongoTemplate mongo, WalletRepository wallets) {
        this.mongo = mongo;
        this.wallets = wallets;
    }

    /** One wallet whose balance and transactions disagree. {@code difference} is the balance minus the transactions. */
    public record Item(String accountNumber, BigDecimal balance, BigDecimal transactions, BigDecimal difference) {
    }

    public record Result(LocalDateTime checkedAt, long wallets, long transactions, long mismatches, long negative,
                         List<Item> items) {
    }

    public Optional<Result> last() {
        return Optional.ofNullable(last);
    }

    @Scheduled(cron = "${wallet.ledger-check.cron:0 30 3 * * *}")
    public void nightly() {
        try {
            Result r = run();
            if (r.mismatches() > 0 || r.negative() > 0) {
                log.warn("Ledger check: {} wallet(s) do not match their transactions, {} negative", r.mismatches(), r.negative());
            }
        } catch (RuntimeException e) {
            log.warn("Ledger check could not run: {}", e.getMessage());
        }
    }

    public synchronized Result run() {
        Map<String, BigDecimal> sums = new HashMap<>();
        long count = 0;
        for (int page = 0; ; page++) {
            Query query = Query.query(Criteria.where("status").is(TransactionStatus.COMPLETED))
                    .with(PageRequest.of(page, PAGE, Sort.by("id")));
            List<Transaction> rows = mongo.find(query, Transaction.class);
            for (Transaction t : rows) {
                if (t.getUserId() == null) {
                    continue;
                }
                sums.merge(t.getUserId(), TransactionMath.signed(t.getType(), t.getAmount()), BigDecimal::add);
                count++;
            }
            if (rows.size() < PAGE) {
                break;
            }
        }
        Result result = compare(sums, wallets.findAll(), count, LocalDateTime.now());
        last = result;
        return result;
    }

    static Result compare(Map<String, BigDecimal> sums, List<Wallet> all, long transactions, LocalDateTime now) {
        List<Item> found = new ArrayList<>();
        long negative = 0;
        for (Wallet w : all) {
            BigDecimal balance = w.getBalance() == null ? BigDecimal.ZERO : w.getBalance();
            BigDecimal ledger = sums.getOrDefault(w.getUserId(), BigDecimal.ZERO);
            if (balance.signum() < 0) {
                negative++;
            }
            BigDecimal difference = balance.subtract(ledger);
            if (difference.abs().compareTo(TOLERANCE) >= 0) {
                found.add(new Item(w.getAccountNumber(), balance.setScale(2, RoundingMode.HALF_UP),
                        ledger.setScale(2, RoundingMode.HALF_UP), difference.setScale(2, RoundingMode.HALF_UP)));
            }
        }
        found.sort(Comparator.comparing((Item i) -> i.difference().abs()).reversed());
        List<Item> listed = found.size() > LISTED ? new ArrayList<>(found.subList(0, LISTED)) : found;
        return new Result(now, all.size(), transactions, found.size(), negative, listed);
    }
}
