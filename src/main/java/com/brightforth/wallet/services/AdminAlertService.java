package com.brightforth.wallet.services;

import com.brightforth.wallet.models.AdjustmentRequest;
import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.GatewayBalanceSnapshotResponse;
import com.brightforth.wallet.models.enums.DepositStatus;
import com.brightforth.wallet.models.enums.DisbursementStatus;
import com.brightforth.wallet.repositories.AdjustmentRequestRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What finance staff should look at first, worked out when asked. Each alert says how serious it is and what to do. Nothing
 * here changes anything. An empty list means there is nothing to act on right now.
 */
@Service
public class AdminAlertService {

    private final MongoTemplate mongo;
    private final AdjustmentRequestRepository adjustments;
    private final GatewayBalanceSnapshotService snapshots;
    private final LedgerCheckService ledger;
    private final long stuckMinutes;

    public AdminAlertService(MongoTemplate mongo, AdjustmentRequestRepository adjustments,
                             GatewayBalanceSnapshotService snapshots, LedgerCheckService ledger,
                             @Value("${wallet.alerts.stuck-minutes:60}") long stuckMinutes) {
        this.mongo = mongo;
        this.adjustments = adjustments;
        this.snapshots = snapshots;
        this.ledger = ledger;
        this.stuckMinutes = stuckMinutes;
    }

    /** {@code severity} is WARNING or INFO. */
    public record Alert(String severity, String kind, String title, String detail) {
    }

    public List<Alert> current() {
        return current(LocalDateTime.now());
    }

    List<Alert> current(LocalDateTime now) {
        List<Alert> out = new ArrayList<>();
        LocalDateTime cutoff = now.minusMinutes(stuckMinutes);

        long deposits = mongo.count(Query.query(Criteria.where("status").is(DepositStatus.PENDING).and("createdAt").lt(cutoff)), Deposit.class);
        if (deposits > 0) {
            out.add(new Alert("WARNING", "STUCK_DEPOSITS", deposits + (deposits == 1 ? " deposit" : " deposits") + " waiting for over " + stuckMinutes + " minutes",
                    "Open Payments to ask the provider what happened, then approve or reject each one."));
        }
        long withdrawals = mongo.count(Query.query(Criteria.where("status").is(DisbursementStatus.PENDING).and("createdAt").lt(cutoff)), Disbursement.class);
        if (withdrawals > 0) {
            out.add(new Alert("WARNING", "STUCK_WITHDRAWALS", withdrawals + (withdrawals == 1 ? " withdrawal" : " withdrawals") + " waiting for over " + stuckMinutes + " minutes",
                    "The money is still held in the person's balance. Open Payments to check each one with its provider."));
        }
        long asked = adjustments.countByStatus(AdjustmentRequest.PENDING);
        if (asked > 0) {
            out.add(new Alert("INFO", "ADJUSTMENTS_WAITING", asked + (asked == 1 ? " balance adjustment is" : " balance adjustments are") + " waiting for a second person",
                    "Open Adjustments. A different staff member than the one who asked has to decide."));
        }
        long frozen = mongo.count(Query.query(Criteria.where("isFrozen").is(true)), Wallet.class);
        if (frozen > 0) {
            out.add(new Alert("INFO", "FROZEN_WALLETS", frozen + (frozen == 1 ? " wallet is frozen" : " wallets are frozen"),
                    "Money cannot move in or out of them. Open Wallets to review."));
        }
        ledger.last().ifPresent(r -> {
            if (r.mismatches() > 0) {
                out.add(new Alert("WARNING", "LEDGER_MISMATCH",
                        r.mismatches() == 1 ? "1 wallet does not match its transactions" : r.mismatches() + " wallets do not match their transactions",
                        "Checked " + r.checkedAt().toString().replace('T', ' ').substring(0, 16) + ". Open Platform to see which and by how much."));
            }
            if (r.negative() > 0) {
                out.add(new Alert("WARNING", "NEGATIVE_BALANCES",
                        r.negative() == 1 ? "1 wallet has a negative balance" : r.negative() + " wallets have a negative balance",
                        "A balance should never go below zero. Open Platform to find it."));
            }
        });
        for (GatewayBalanceSnapshotResponse s : snapshots.getLatestSavedBalances()) {
            if ("ERROR".equalsIgnoreCase(s.getStatus())) {
                out.add(new Alert("WARNING", "GATEWAY_CHECK_FAILED", s.getProvider() + " balance check failed",
                        s.getMessage() == null ? "Check the provider keys and try again from Providers." : s.getMessage()));
            } else if (s.getLastUpdated() != null && Duration.between(s.getLastUpdated(), now).toHours() >= 24) {
                out.add(new Alert("INFO", "GATEWAY_STALE", s.getProvider() + " balance was last checked over a day ago",
                        "Open Providers and check it, so you know the account can cover payouts."));
            }
        }
        return out;
    }
}
