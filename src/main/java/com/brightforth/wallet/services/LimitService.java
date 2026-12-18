package com.brightforth.wallet.services;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.SpendingLimit;
import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.models.enums.TransactionType;
import com.brightforth.wallet.repositories.SpendingLimitRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import com.brightforth.wallet.utils.TransactionMath;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * How much money can leave a wallet. Two limits apply to withdrawals, transfers and paid requests: the most one payment
 * may take (everything it costs, fee included), and the most that may leave in any 24 hours. The platform sets both. A
 * person may set a lower daily limit of their own, which is a cheap protection if someone else ever gets hold of their
 * session. The 24 hours roll, so there is no midnight at which the allowance quietly resets.
 */
@Service
public class LimitService {

    static final BigDecimal LOWEST_DAILY = new BigDecimal("1");

    private final WalletRepository wallets;
    private final SpendingLimitRepository mine;
    private final MongoTemplate mongo;
    private final PendingWithdrawals pending;
    private final QuoteService quotes;
    private final NotificationService notifications;
    private final BigDecimal perTransactionUsd;
    private final BigDecimal platformDailyUsd;

    public LimitService(WalletRepository wallets, SpendingLimitRepository mine, MongoTemplate mongo,
                        PendingWithdrawals pending, QuoteService quotes, NotificationService notifications,
                        @Value("${wallet.limits.per-transaction-usd:2000}") BigDecimal perTransactionUsd,
                        @Value("${wallet.limits.daily-usd:5000}") BigDecimal platformDailyUsd) {
        this.wallets = wallets;
        this.mine = mine;
        this.mongo = mongo;
        this.pending = pending;
        this.quotes = quotes;
        this.notifications = notifications;
        this.perTransactionUsd = perTransactionUsd;
        this.platformDailyUsd = platformDailyUsd;
    }

    /** All amounts in US dollars. {@code myDailyUsd} is null when the person set none. */
    public record Limits(BigDecimal perTransactionUsd, BigDecimal platformDailyUsd, BigDecimal myDailyUsd,
                         BigDecimal dailyUsd, BigDecimal spentUsd, BigDecimal leftUsd) {
    }

    private Wallet walletOf(String email) {
        return wallets.findByAccountNumber(email)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for email: " + email));
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** What has left the wallet in the last 24 hours, plus withdrawals still waiting to be confirmed. */
    BigDecimal spent(Wallet wallet, LocalDateTime now) {
        Query query = Query.query(Criteria.where("userId").is(wallet.getUserId()).and("createdAt").gte(now.minusHours(24)));
        BigDecimal total = BigDecimal.ZERO;
        for (Transaction t : mongo.find(query, Transaction.class)) {
            boolean outgoing = t.getType() == TransactionType.DISBURSEMENT || t.getType() == TransactionType.TRANSFER;
            if (!outgoing || t.getStatus() != TransactionStatus.COMPLETED) {
                continue;
            }
            BigDecimal signed = TransactionMath.signed(t.getType(), t.getAmount());
            if (signed.signum() < 0) {
                total = total.add(signed.abs());
            }
        }
        return total.add(pending.reservedUsd(wallet.getId()));
    }

    public Limits limits(String email) {
        Wallet wallet = walletOf(email);
        BigDecimal own = mine.findByUserId(wallet.getUserId()).map(SpendingLimit::getDailyUsd).orElse(null);
        BigDecimal daily = own == null ? platformDailyUsd : own.min(platformDailyUsd);
        BigDecimal spent = spent(wallet, LocalDateTime.now());
        return new Limits(money(perTransactionUsd), money(platformDailyUsd), own == null ? null : money(own),
                money(daily), money(spent), money(daily.subtract(spent).max(BigDecimal.ZERO)));
    }

    /** Sets the person's own daily limit. Null removes it. It cannot be above the platform's. */
    public Limits setDaily(String userId, String email, BigDecimal dailyUsd) {
        Wallet wallet = walletOf(email);
        if (dailyUsd == null) {
            mine.findByUserId(userId).ifPresent(mine::delete);
            notifications.add(userId, "LIMIT", "Daily limit removed",
                    "Your own daily limit was removed. The platform limit of USD " + money(platformDailyUsd) + " applies.");
            return limits(email);
        }
        if (dailyUsd.compareTo(LOWEST_DAILY) < 0) {
            throw new IllegalArgumentException("The daily limit must be at least USD 1.");
        }
        if (dailyUsd.compareTo(platformDailyUsd) > 0) {
            throw new IllegalArgumentException("The daily limit cannot be above the platform limit of USD " + money(platformDailyUsd) + ".");
        }
        SpendingLimit row = mine.findByUserId(userId).orElseGet(SpendingLimit::new);
        row.setUserId(wallet.getUserId());
        row.setDailyUsd(money(dailyUsd));
        row.setUpdatedAt(LocalDateTime.now());
        mine.save(row);
        notifications.add(userId, "LIMIT", "Daily limit changed", "Your own daily limit is now USD " + money(dailyUsd) + ".");
        return limits(email);
    }

    /**
     * Refuses a payment that is over a limit, with a sentence that says which limit and what is left. {@code type} is
     * WITHDRAWAL or TRANSFER. The amount is priced in US dollars the same way the price check prices it.
     */
    public void check(String email, String type, String provider, BigDecimal amount, String currency) {
        String gateway = provider == null || provider.isBlank() ? "MPESA" : provider.trim().toUpperCase(Locale.ROOT);
        String entered = currency == null || currency.isBlank()
                ? ("MPESA".equals(gateway) && "WITHDRAWAL".equals(type) ? "KES" : "USD") : currency;
        BigDecimal out = quotes.quote(email, type, "TRANSFER".equals(type) ? "WALLET" : gateway, amount, entered).totalUsd();
        if (out.compareTo(perTransactionUsd) > 0) {
            throw new IllegalStateException("This payment costs USD " + money(out) + ", which is above the limit of USD "
                    + money(perTransactionUsd) + " for a single payment. Split it into smaller payments.");
        }
        Limits l = limits(email);
        if (out.compareTo(l.leftUsd()) > 0) {
            boolean own = l.myDailyUsd() != null && l.myDailyUsd().compareTo(l.platformDailyUsd()) < 0;
            throw new IllegalStateException("This payment costs USD " + money(out) + ", which is over your daily limit of USD "
                    + l.dailyUsd() + ". USD " + l.spentUsd() + " has left your wallet in the last 24 hours, so USD "
                    + l.leftUsd() + " is left." + (own ? " You set this limit yourself. You can change it under Spending limits." : ""));
        }
    }
}
