package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Disbursement;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How each payment provider has been doing lately: how many deposits and withdrawals started, how many finished or
 * failed, how many are still waiting and for how long, and the failure reason seen most often. It counts records, not
 * money, because deposits and withdrawals are kept in different currencies.
 */
@Service
public class ProviderStatsService {

    private static final int MOST_RECORDS = 50_000;
    private static final List<String> ORDER = List.of("MPESA", "STRIPE", "PAYPAL", "FLUTTERWAVE", "NOWPAYMENTS");

    private final MongoTemplate mongo;

    public ProviderStatsService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** {@code successRate} is a whole percent of the finished ones, or null while none has finished. */
    public record Row(String provider, String kind, long total, long success, long failed, long pending,
                      Integer successRate, Long oldestPendingMinutes, String commonFailure) {
    }

    private record Sample(String provider, String status, LocalDateTime createdAt, String failure) {
    }

    public List<Row> stats(int days) {
        int window = Math.min(Math.max(days, 1), 90);
        LocalDateTime now = LocalDateTime.now();
        Query query = Query.query(Criteria.where("createdAt").gte(now.minusDays(window))).limit(MOST_RECORDS);
        return summarize(mongo.find(query, Deposit.class), mongo.find(query, Disbursement.class), now);
    }

    static List<Row> summarize(List<Deposit> deposits, List<Disbursement> disbursements, LocalDateTime now) {
        List<Sample> in = new ArrayList<>();
        for (Deposit d : deposits) {
            in.add(new Sample(d.getProvider(), d.getStatus() == null ? "" : d.getStatus().name(), d.getCreatedAt(), d.getFailureReason()));
        }
        List<Sample> out = new ArrayList<>();
        for (Disbursement d : disbursements) {
            out.add(new Sample(d.getProvider(), d.getStatus() == null ? "" : d.getStatus().name(), d.getCreatedAt(), d.getFailureReason()));
        }
        List<Row> rows = new ArrayList<>();
        for (String provider : ORDER) {
            add(rows, provider, "DEPOSIT", in, now);
            add(rows, provider, "WITHDRAWAL", out, now);
        }
        return rows;
    }

    private static void add(List<Row> rows, String provider, String kind, List<Sample> all, LocalDateTime now) {
        long total = 0;
        long success = 0;
        long failed = 0;
        long pending = 0;
        LocalDateTime oldest = null;
        Map<String, Integer> reasons = new LinkedHashMap<>();
        for (Sample s : all) {
            if (s.provider() == null || !provider.equals(s.provider().toUpperCase(Locale.ROOT))) {
                continue;
            }
            total++;
            switch (s.status()) {
                case "SUCCESS" -> success++;
                case "FAILED" -> {
                    failed++;
                    String why = s.failure() == null ? "" : s.failure().trim();
                    if (!why.isEmpty()) {
                        reasons.merge(why.length() > 80 ? why.substring(0, 80) : why, 1, Integer::sum);
                    }
                }
                case "PENDING" -> {
                    pending++;
                    if (s.createdAt() != null && (oldest == null || s.createdAt().isBefore(oldest))) {
                        oldest = s.createdAt();
                    }
                }
                default -> {
                }
            }
        }
        if (total == 0) {
            return;
        }
        long finished = success + failed;
        Integer rate = finished == 0 ? null : (int) Math.round(100.0 * success / finished);
        String common = null;
        int best = 0;
        for (Map.Entry<String, Integer> e : reasons.entrySet()) {
            if (e.getValue() > best) {
                best = e.getValue();
                common = e.getKey();
            }
        }
        rows.add(new Row(provider, kind, total, success, failed, pending, rate,
                oldest == null ? null : Duration.between(oldest, now).toMinutes(), common));
    }
}
