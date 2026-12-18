package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.enums.DisbursementStatus;
import com.brightforth.wallet.repositories.DisbursementRepository;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class PendingWithdrawalsTest {

    private static Disbursement waiting(String usd) {
        Disbursement d = new Disbursement();
        d.setStatus(DisbursementStatus.PENDING);
        d.setTotalDebitedUsd(usd == null ? null : new BigDecimal(usd));
        return d;
    }

    @Test
    void addsUpWhatTheWaitingWithdrawalsWillTake() {
        DisbursementRepository repository = mock(DisbursementRepository.class);
        when(repository.findByWalletIdAndStatus("w1", DisbursementStatus.PENDING))
                .thenReturn(List.of(waiting("10.30"), waiting("4.70"), waiting(null)));
        PendingWithdrawals pending = new PendingWithdrawals(repository);
        assertEquals(0, new BigDecimal("15.00").compareTo(pending.reservedUsd("w1")));
    }

    @Test
    void aWalletWithNothingWaitingHoldsNothing() {
        DisbursementRepository repository = mock(DisbursementRepository.class);
        when(repository.findByWalletIdAndStatus("w2", DisbursementStatus.PENDING)).thenReturn(List.of());
        assertEquals(0, BigDecimal.ZERO.compareTo(new PendingWithdrawals(repository).reservedUsd("w2")));
    }

    @Test
    void theShortageMessageSaysWhatIsFreeAndWhatIsNeeded() {
        String text = PendingWithdrawals.shortage(new BigDecimal("50"), new BigDecimal("40"), new BigDecimal("25"));
        assertTrue(text.contains("USD 40.00"), text);
        assertTrue(text.contains("USD 10.00 is free"), text);
        assertTrue(text.contains("needs USD 25.00"), text);
    }
}
