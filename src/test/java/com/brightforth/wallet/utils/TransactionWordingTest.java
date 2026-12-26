package com.brightforth.wallet.utils;

import com.brightforth.wallet.models.Disbursement;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TransactionWordingTest {

    private static Disbursement payout(String channel, String kind, String destination) {
        Disbursement d = new Disbursement();
        d.setProvider("MPESA");
        d.setChannel(channel);
        d.setDestinationKind(kind);
        d.setDestination(destination);
        d.setAmount(new BigDecimal("0.08"));
        d.setCurrency("USD");
        d.setNativeAmount(new BigDecimal("10"));
        d.setNativeCurrency("KES");
        return d;
    }

    @Test
    void phonePayoutsNameTheAccountTheyReach() {
        assertEquals("M-Pesa number", TransactionWording.destinationLabel(payout("B2C", null, "254708374149")));
        assertEquals("Pochi la Biashara number", TransactionWording.destinationLabel(payout("B2C_POCHI", null, "254705912645")));
        assertEquals("+254705912645", TransactionWording.destination(payout("B2C_POCHI", null, "254705912645")));
    }

    @Test
    void businessPayoutsSayTillOrPaybill() {
        assertEquals("Till number", TransactionWording.destinationLabel(payout("B2B_WALLET", "TILL", "123456")));
        assertEquals("Paybill number", TransactionWording.destinationLabel(payout("B2B", "PAYBILL", "600000")));
        assertEquals("Till or paybill number", TransactionWording.destinationLabel(payout("B2B", null, "600000")));
    }

    @Test
    void theNameIsShownWithoutTheNumberInFront() {
        Disbursement d = payout("B2C", null, "254708374149");
        d.setReceiverName("254708374149 - John Doe");
        assertEquals("John Doe", TransactionWording.registeredName(d));
        assertEquals("KES 10.00", TransactionWording.nativeAmount(d));
    }

    @Test
    void aFeeIsOnlyShownWhenThereIsOne() {
        Disbursement d = payout("B2C", null, "254708374149");
        d.setTotalDebitedUsd(new BigDecimal("0.08"));
        assertNull(TransactionWording.total(d));
        d.setTotalDebitedUsd(new BigDecimal("0.09"));
        assertEquals(new BigDecimal("0.09"), TransactionWording.total(d));
    }
}
