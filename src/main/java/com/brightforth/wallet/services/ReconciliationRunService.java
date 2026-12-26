package com.brightforth.wallet.services;

import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.ReconciliationRun;
import com.brightforth.wallet.models.enums.DepositStatus;
import com.brightforth.wallet.models.enums.DisbursementStatus;
import com.brightforth.wallet.repositories.DepositRepository;
import com.brightforth.wallet.repositories.DisbursementRepository;
import com.brightforth.wallet.repositories.ReconciliationRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Settles pending deposits and withdrawals by asking each gateway what happened, using the same check as the Reconcile
 * button a person sees on their own record.
 *
 * It runs on its own every ten minutes for records older than ten minutes, and a staff member can run it whenever they
 * like, for everyone or for one person. Each run is saved so there is a history of what was settled and when. A scheduled
 * run is only saved when it had something to look at.
 *
 * A deposit is closed or credited only by the gateway's answer or when its time to be completed has run out. A withdrawal
 * is only ever settled by the gateway's answer, never because it is old, because the wallet is charged when the money
 * leaves and closing one on a guess could leave money paid out and never charged. M-Pesa deposits are only looked at for
 * the first day because Safaricom stops answering about older prompts, and M-Pesa withdrawals are left to the stuck
 * withdrawal flagging since Safaricom answers a status question by callback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReconciliationRunService {

    private static final long SCHEDULED_MIN_AGE_MINUTES = 10;
    private static final long MANUAL_MIN_AGE_MINUTES = 2;
    private static final long MPESA_MAX_AGE_HOURS = 24;
    private static final int NOTES = 40;
    private static final List<String> DEPOSIT_PROVIDERS = List.of("PAYPAL", "STRIPE", "FLUTTERWAVE", "NOWPAYMENTS", "MPESA");
    private static final Set<String> WITHDRAWAL_PROVIDERS = Set.of("PAYPAL", "STRIPE", "FLUTTERWAVE", "NOWPAYMENTS");

    private final DepositRepository depositRepository;
    private final DisbursementRepository disbursementRepository;
    private final UserReconciliationService reconciliationService;
    private final ReconciliationRunRepository runs;
    private final LedgerCheckService ledgerCheckService;
    private final PullTransactionService pullTransactionService;
    private final com.brightforth.wallet.config.MpesaConfig mpesaConfig;
    private final java.util.Map<String, LocalDateTime> askedSafaricom = new java.util.concurrent.ConcurrentHashMap<>();

    private final ReentrantLock busy = new ReentrantLock();

    @Scheduled(initialDelay = 2 * 60 * 1000, fixedDelay = 10 * 60 * 1000)
    public void runScheduled() {
        if (!busy.tryLock()) {
            return;
        }
        try {
            run("SCHEDULED", "system", null, SCHEDULED_MIN_AGE_MINUTES, false);
        } catch (RuntimeException e) {
            log.warn("Scheduled reconciliation could not finish: {}", e.getMessage());
        } finally {
            busy.unlock();
        }
    }

    /**
     * Started by a staff member. Limited to one person's records when {@code userId} is given. It also compares every
     * balance with its transactions when it covers everyone.
     */
    public ReconciliationRun runManual(String staffId, String userId) {
        if (!busy.tryLock()) {
            throw new IllegalStateException("A reconciliation is already running. Try again in a minute.");
        }
        try {
            String who = userId == null || userId.isBlank() ? null : userId.trim();
            return run("MANUAL", staffId, who, MANUAL_MIN_AGE_MINUTES, who == null);
        } finally {
            busy.unlock();
        }
    }

    public Page<ReconciliationRun> history(Pageable pageable) {
        return runs.findAllByOrderByStartedAtDesc(pageable);
    }

    private ReconciliationRun run(String source, String startedBy, String userId, long minAgeMinutes, boolean withLedger) {
        ReconciliationRun run = new ReconciliationRun();
        run.setSource(source);
        run.setStartedBy(startedBy);
        run.setScope(userId == null ? "Everyone" : userId);
        run.setStartedAt(LocalDateTime.now());

        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(minAgeMinutes);
        settleDeposits(run, cutoff, userId);
        settleWithdrawals(run, cutoff, userId);
        if (userId == null) {
            pullPayments(run);
        }
        run.setStillPending(run.getDepositsLooked() + run.getWithdrawalsLooked()
                - run.getDepositsSettled() - run.getWithdrawalsSettled());

        if (withLedger) {
            try {
                LedgerCheckService.Result ledger = ledgerCheckService.run();
                run.setLedgerMismatches(ledger.mismatches());
                run.setLedgerNegative(ledger.negative());
                if (ledger.mismatches() > 0) {
                    note(run, ledger.mismatches() + " wallet(s) have a balance that does not match their transactions.");
                }
            } catch (RuntimeException e) {
                log.warn("Ledger check inside a reconciliation run failed: {}", e.getMessage());
                note(run, "The balance check could not run: " + e.getMessage());
            }
        }

        run.setFinishedAt(LocalDateTime.now());
        boolean looked = run.getDepositsLooked() + run.getWithdrawalsLooked() > 0;
        if (!"SCHEDULED".equals(source) || looked) {
            runs.save(run);
        }
        if (run.getDepositsSettled() + run.getWithdrawalsSettled() > 0) {
            log.info("Reconciliation ({}) settled {} deposit(s) and {} withdrawal(s)", source,
                    run.getDepositsSettled(), run.getWithdrawalsSettled());
        }
        return run;
    }

    private void settleDeposits(ReconciliationRun run, LocalDateTime cutoff, String userId) {
        LocalDateTime mpesaOldest = LocalDateTime.now().minusHours(MPESA_MAX_AGE_HOURS);
        for (String provider : DEPOSIT_PROVIDERS) {
            List<Deposit> pending = depositRepository.findByProviderAndStatusAndCreatedAtBefore(provider, DepositStatus.PENDING, cutoff);
            for (Deposit deposit : pending) {
                if (userId != null && !userId.equals(deposit.getUserId())) {
                    continue;
                }
                if ("MPESA".equals(provider) && (deposit.getCreatedAt() == null || deposit.getCreatedAt().isBefore(mpesaOldest))) {
                    continue;
                }
                run.setDepositsLooked(run.getDepositsLooked() + 1);
                try {
                    UserReconciliationService.Outcome outcome = reconciliationService.sweepDeposit(deposit);
                    if (outcome.changed()) {
                        run.setDepositsSettled(run.getDepositsSettled() + 1);
                        note(run, "Deposit " + deposit.getId() + " (" + label(provider) + "): " + outcome.message());
                    }
                } catch (RuntimeException e) {
                    run.setErrors(run.getErrors() + 1);
                    note(run, "Deposit " + deposit.getId() + " (" + label(provider) + ") could not be checked: " + e.getMessage());
                    log.warn("Sweep of pending deposit failed: depositId={} provider={} error={}", deposit.getId(), provider, e.getMessage());
                }
            }
        }
    }

    private void settleWithdrawals(ReconciliationRun run, LocalDateTime cutoff, String userId) {
        List<Disbursement> pending = disbursementRepository.findByStatusAndCreatedAtBefore(DisbursementStatus.PENDING, cutoff);
        for (Disbursement d : pending) {
            String provider = d.getProvider() == null ? "" : d.getProvider().toUpperCase();
            if (d.getUserId() == null || !(WITHDRAWAL_PROVIDERS.contains(provider) || mayAskSafaricom(provider, d))) {
                continue;
            }
            if (userId != null && !userId.equals(d.getUserId())) {
                continue;
            }
            run.setWithdrawalsLooked(run.getWithdrawalsLooked() + 1);
            try {
                UserReconciliationService.Outcome outcome = reconciliationService.sweepWithdrawal(d);
                if (outcome.changed()) {
                    run.setWithdrawalsSettled(run.getWithdrawalsSettled() + 1);
                    note(run, "Withdrawal " + d.getId() + " (" + label(provider) + "): " + outcome.message());
                }
            } catch (RuntimeException e) {
                run.setErrors(run.getErrors() + 1);
                note(run, "Withdrawal " + d.getId() + " (" + label(provider) + ") could not be checked: " + e.getMessage());
                log.warn("Sweep of pending withdrawal failed: id={} provider={} error={}", d.getId(), provider, e.getMessage());
            }
        }
    }

    /**
     * M-Pesa payouts are settled by asking Transaction Status. It answers later by callback and each question is saved,
     * so one payout is asked about at most every half hour, and only for two days.
     */
    private boolean mayAskSafaricom(String provider, Disbursement d) {
        String initiator = mpesaConfig.getTransactionStatus().getInitiatorName();
        if (!"MPESA".equals(provider) || initiator == null || initiator.isBlank() || d.getCreatedAt() == null
                || d.getCreatedAt().isBefore(LocalDateTime.now().minusHours(48))) {
            return false;
        }
        LocalDateTime before = askedSafaricom.get(d.getId());
        if (before != null && before.isAfter(LocalDateTime.now().minusMinutes(30))) {
            return false;
        }
        askedSafaricom.put(d.getId(), LocalDateTime.now());
        return true;
    }

    private void pullPayments(ReconciliationRun run) {
        if (!pullTransactionService.configured()) {
            return;
        }
        try {
            var pulled = pullTransactionService.queryAndReconcileDefault();
            if (!pulled.isSuccess()) {
                run.setErrors(run.getErrors() + 1);
                note(run, "Payments could not be read from M-Pesa: " + pulled.getMessage());
                return;
            }
            int recovered = pulled.getRecovered() == null ? 0 : pulled.getRecovered();
            if (recovered > 0) {
                run.setDepositsLooked(run.getDepositsLooked() + recovered);
                run.setDepositsSettled(run.getDepositsSettled() + recovered);
                note(run, recovered + " M-Pesa payment(s) that had not reached a wallet were credited.");
            }
            if (pulled.getUnmatched() != null && pulled.getUnmatched() > 0) {
                note(run, pulled.getUnmatched() + " M-Pesa payment(s) match no wallet. See Unmatched.");
            }
        } catch (RuntimeException e) {
            run.setErrors(run.getErrors() + 1);
            note(run, "Payments could not be read from M-Pesa: " + e.getMessage());
            log.warn("Pull Transactions inside a reconciliation run failed: {}", e.getMessage());
        }
    }

    private static void note(ReconciliationRun run, String line) {
        if (run.getNotes().size() < NOTES) {
            run.getNotes().add(line);
        }
    }

    private static String label(String provider) {
        return switch (provider) {
            case "MPESA" -> "M-Pesa";
            case "PAYPAL" -> "PayPal";
            case "STRIPE" -> "Stripe";
            case "FLUTTERWAVE" -> "Flutterwave";
            case "NOWPAYMENTS" -> "NOWPayments";
            default -> provider;
        };
    }
}
