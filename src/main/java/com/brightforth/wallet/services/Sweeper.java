package com.brightforth.wallet.services;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Finishes what a crash, a timeout or a lost callback left half done. Everything it does is safe to repeat, because every ledger
 * posting has a key, and every outcome is claimed once.
 */
@Component
public class Sweeper {
    private static final Logger log = LoggerFactory.getLogger(Sweeper.class);

    private final Paybill paybill;
    private final Deposits deposits;
    private final Withdrawals withdrawals;

    public Sweeper(Paybill paybill, Deposits deposits, Withdrawals withdrawals) {
        this.paybill = paybill;
        this.deposits = deposits;
        this.withdrawals = withdrawals;
    }

    @Scheduled(initialDelayString = "${wallet.sweep.initial-delay-ms:15000}", fixedDelayString = "${wallet.sweep.interval-ms:30000}")
    void run() {
        try {
            paybill.sweep();
        } catch (RuntimeException e) {
            log.warn("The paybill sweep failed: {}", e.getClass().getSimpleName());
        }
        try {
            deposits.sweep();
        } catch (RuntimeException e) {
            log.warn("The deposit sweep failed: {}", e.getClass().getSimpleName());
        }
        try {
            withdrawals.sweep();
        } catch (RuntimeException e) {
            log.warn("The withdrawal sweep failed: {}", e.getClass().getSimpleName());
        }
    }
}
