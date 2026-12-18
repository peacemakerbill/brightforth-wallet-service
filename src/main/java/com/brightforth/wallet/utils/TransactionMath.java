package com.brightforth.wallet.utils;

import com.brightforth.wallet.models.enums.TransactionType;
import java.math.BigDecimal;

/**
 * Which way a recorded transaction moved the balance. Most rows are stored with their own sign (money out is
 * negative), but a payment into a campaign and a disbursement are always money out, whatever sign they were stored
 * with, so those two are forced negative. Statements and the history list use this so a contribution is never counted
 * as a credit.
 */
public final class TransactionMath {

    private TransactionMath() {
    }

    /** Positive when the balance went up, negative when it went down. */
    public static BigDecimal signed(TransactionType type, BigDecimal amount) {
        if (amount == null) {
            return BigDecimal.ZERO;
        }
        if (type == TransactionType.PAYMENT || type == TransactionType.DISBURSEMENT) {
            return amount.abs().negate();
        }
        return amount;
    }

    public static boolean isCredit(TransactionType type, BigDecimal amount) {
        return signed(type, amount).signum() > 0;
    }
}
