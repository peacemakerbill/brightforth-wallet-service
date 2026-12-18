package com.brightforth.wallet.services;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.repositories.TransactionRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import com.brightforth.wallet.utils.TransactionMath;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The history, receipts and statements of one wallet. Every figure is worked out from the recorded transactions and
 * the balance the wallet holds now, going backwards, so the opening and closing balance of any period are exact and the
 * balance after each row adds up to the next.
 */
@Service
@RequiredArgsConstructor
public class StatementService {

    private final WalletRepository walletRepository;
    private final TransactionRepository transactionRepository;

    /** One row of history. The amount is signed: money in is positive and money out is negative. */
    public record Entry(String id, String type, String status, BigDecimal amount, String direction, String currency,
                        String description, String reference, String providerReference, LocalDateTime createdAt,
                        BigDecimal balanceAfter) {
    }

    public record HistoryPage(List<Entry> items, int page, int size, long total, boolean hasMore) {
    }

    public record Statement(String accountNumber, LocalDate from, LocalDate to, BigDecimal openingBalance,
                            BigDecimal closingBalance, BigDecimal totalCredits, BigDecimal totalDebits, int count,
                            List<Entry> entries) {
    }

    private Wallet walletOf(String email) {
        return walletRepository.findByAccountNumber(email)
                .orElseThrow(() -> new WalletNotFoundException("Wallet not found for email: " + email));
    }

    /** Every transaction of the wallet, newest first. Only finished ones leave a balance behind them. */
    List<Entry> all(Wallet wallet) {
        List<Transaction> rows = transactionRepository.findByUserIdOrderByCreatedAtDesc(wallet.getUserId());
        BigDecimal running = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        List<Entry> out = new ArrayList<>(rows.size());
        for (Transaction t : rows) {
            BigDecimal signed = TransactionMath.signed(t.getType(), t.getAmount());
            boolean counts = t.getStatus() == TransactionStatus.COMPLETED;
            out.add(new Entry(t.getId(),
                    t.getType() == null ? null : t.getType().name(),
                    t.getStatus() == null ? null : t.getStatus().name(),
                    signed, signed.signum() < 0 ? "DEBIT" : "CREDIT", "USD",
                    t.getDescription(), t.getReference(), t.getProviderReference(), t.getCreatedAt(),
                    counts ? running : null));
            if (counts) {
                running = running.subtract(signed);
            }
        }
        return out;
    }

    private static boolean inRange(LocalDateTime at, LocalDate from, LocalDate to) {
        if (at == null) {
            return from == null && to == null;
        }
        LocalDate day = at.toLocalDate();
        return (from == null || !day.isBefore(from)) && (to == null || !day.isAfter(to));
    }

    /** One type, or several separated by commas (a withdrawal is recorded under two of them). */
    private static java.util.Set<String> parseTypes(String type) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (type != null) {
            for (String part : type.split(",")) {
                String t = part.trim().toUpperCase(Locale.ROOT);
                if (!t.isEmpty()) {
                    out.add(t);
                }
            }
        }
        return out;
    }

    private static boolean matches(Entry e, String needle) {
        for (String field : new String[]{e.description(), e.reference(), e.providerReference(), e.type(),
                e.amount() == null ? null : e.amount().abs().toPlainString()}) {
            if (field != null && field.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    public HistoryPage search(String email, String type, String status, LocalDate from, LocalDate to, String q,
                              int page, int size) {
        Wallet wallet = walletOf(email);
        int pageSize = Math.min(Math.max(size, 1), 100);
        int pageIndex = Math.min(Math.max(page, 0), 100_000);
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        java.util.Set<String> types = parseTypes(type);
        List<Entry> hits = all(wallet).stream()
                .filter(e -> types.isEmpty() || types.contains(e.type()))
                .filter(e -> status == null || status.isBlank() || status.equalsIgnoreCase(e.status()))
                .filter(e -> inRange(e.createdAt(), from, to))
                .filter(e -> needle.isEmpty() || matches(e, needle))
                .toList();
        int start = Math.min(pageIndex * pageSize, hits.size());
        int end = Math.min(start + pageSize, hits.size());
        return new HistoryPage(hits.subList(start, end), pageIndex, pageSize, hits.size(), end < hits.size());
    }

    /** One transaction of this wallet, for a receipt. Someone else's transaction is simply not found. */
    public Entry receipt(String email, String id) {
        Wallet wallet = walletOf(email);
        return all(wallet).stream().filter(e -> id != null && id.equals(e.id())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That transaction was not found."));
    }

    /** A statement for the days from the first date to the last (today when none is given), oldest row first. */
    public Statement statement(String email, LocalDate from, LocalDate to) {
        if (from == null) {
            throw new IllegalArgumentException("Choose the first day of the statement.");
        }
        Wallet wallet = walletOf(email);
        LocalDate last = to == null ? LocalDate.now() : to;
        if (last.isBefore(from)) {
            throw new IllegalArgumentException("The last day is before the first day.");
        }
        BigDecimal balance = wallet.getBalance() == null ? BigDecimal.ZERO : wallet.getBalance();
        BigDecimal sinceStart = BigDecimal.ZERO;
        BigDecimal afterEnd = BigDecimal.ZERO;
        BigDecimal credits = BigDecimal.ZERO;
        BigDecimal debits = BigDecimal.ZERO;
        List<Entry> inside = new ArrayList<>();
        for (Entry e : all(wallet)) {
            if (e.createdAt() == null) {
                continue;
            }
            LocalDate day = e.createdAt().toLocalDate();
            boolean done = "COMPLETED".equals(e.status());
            if (!day.isBefore(from) && done) {
                sinceStart = sinceStart.add(e.amount());
            }
            if (day.isAfter(last) && done) {
                afterEnd = afterEnd.add(e.amount());
            }
            if (!day.isBefore(from) && !day.isAfter(last)) {
                inside.add(e);
                if (done) {
                    if (e.amount().signum() > 0) {
                        credits = credits.add(e.amount());
                    } else {
                        debits = debits.add(e.amount().abs());
                    }
                }
            }
        }
        List<Entry> oldestFirst = new ArrayList<>(inside);
        java.util.Collections.reverse(oldestFirst);
        return new Statement(wallet.getAccountNumber(), from, last, balance.subtract(sinceStart),
                balance.subtract(afterEnd), credits, debits, oldestFirst.size(), oldestFirst);
    }

    /** The statement as a spreadsheet file. Text that could be read as a formula is made safe. */
    public String csv(Statement s) {
        StringBuilder out = new StringBuilder("Date,Type,Status,Description,Reference,Amount (USD),Balance after (USD)\n");
        for (Entry e : s.entries()) {
            out.append(text(e.createdAt() == null ? "" : e.createdAt().toString().replace('T', ' '))).append(',')
                    .append(text(e.type())).append(',')
                    .append(text(e.status())).append(',')
                    .append(text(e.description())).append(',')
                    .append(text(e.reference())).append(',')
                    .append(e.amount() == null ? "" : e.amount().toPlainString()).append(',')
                    .append(e.balanceAfter() == null ? "" : e.balanceAfter().toPlainString()).append('\n');
        }
        out.append('\n')
                .append("Opening balance,,,,,").append(s.openingBalance().toPlainString()).append(",\n")
                .append("Total in,,,,,").append(s.totalCredits().toPlainString()).append(",\n")
                .append("Total out,,,,,").append(s.totalDebits().toPlainString()).append(",\n")
                .append("Closing balance,,,,,").append(s.closingBalance().toPlainString()).append(",\n");
        return out.toString();
    }

    private static String text(String value) {
        String v = value == null ? "" : value.replace("\r", " ").replace("\n", " ");
        if (!v.isEmpty() && "=+-@\t".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }
}
