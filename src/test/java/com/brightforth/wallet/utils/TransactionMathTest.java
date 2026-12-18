package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.brightforth.wallet.models.enums.TransactionType;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class TransactionMathTest {

    @Test
    void aPaymentIntoACampaignIsMoneyOutEvenWhenItWasStoredPositive() {
        assertEquals(0, new BigDecimal("-5").compareTo(TransactionMath.signed(TransactionType.PAYMENT, new BigDecimal("5"))));
        assertFalse(TransactionMath.isCredit(TransactionType.PAYMENT, new BigDecimal("5")));
    }

    @Test
    void aDisbursementIsMoneyOutWhateverTheSign() {
        assertEquals(0, new BigDecimal("-7.25").compareTo(TransactionMath.signed(TransactionType.DISBURSEMENT, new BigDecimal("-7.25"))));
        assertEquals(0, new BigDecimal("-7.25").compareTo(TransactionMath.signed(TransactionType.DISBURSEMENT, new BigDecimal("7.25"))));
    }

    @Test
    void otherKindsKeepTheSignTheyWereStoredWith() {
        assertTrue(TransactionMath.isCredit(TransactionType.DEPOSIT, new BigDecimal("30")));
        assertTrue(TransactionMath.isCredit(TransactionType.REFUND, new BigDecimal("4")));
        assertFalse(TransactionMath.isCredit(TransactionType.REFUND, new BigDecimal("-4")));
        assertFalse(TransactionMath.isCredit(TransactionType.TRANSFER, new BigDecimal("-10")));
        assertTrue(TransactionMath.isCredit(TransactionType.TRANSFER, new BigDecimal("10")));
    }

    @Test
    void nothingRecordedMeansZero() {
        assertEquals(0, BigDecimal.ZERO.compareTo(TransactionMath.signed(TransactionType.DEPOSIT, null)));
    }
}
