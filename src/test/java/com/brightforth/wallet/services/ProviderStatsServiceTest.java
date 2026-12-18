package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.enums.DepositStatus;
import com.brightforth.wallet.models.enums.DisbursementStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ProviderStatsServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    private static Deposit deposit(String provider, DepositStatus status, int minutesAgo, String why) {
        Deposit d = new Deposit();
        d.setProvider(provider);
        d.setStatus(status);
        d.setCreatedAt(NOW.minusMinutes(minutesAgo));
        d.setFailureReason(why);
        return d;
    }

    private static Disbursement withdrawal(String provider, DisbursementStatus status, int minutesAgo) {
        Disbursement d = new Disbursement();
        d.setProvider(provider);
        d.setStatus(status);
        d.setCreatedAt(NOW.minusMinutes(minutesAgo));
        return d;
    }

    @Test
    void countsSuccessRateAndTheOldestPendingOne() {
        List<ProviderStatsService.Row> rows = ProviderStatsService.summarize(List.of(
                deposit("MPESA", DepositStatus.SUCCESS, 5, null),
                deposit("MPESA", DepositStatus.SUCCESS, 6, null),
                deposit("mpesa", DepositStatus.FAILED, 7, "Request cancelled by user"),
                deposit("MPESA", DepositStatus.FAILED, 8, "Request cancelled by user"),
                deposit("MPESA", DepositStatus.FAILED, 9, "Insufficient funds"),
                deposit("MPESA", DepositStatus.PENDING, 90, null),
                deposit("MPESA", DepositStatus.PENDING, 20, null)), List.of(), NOW);
        assertEquals(1, rows.size());
        ProviderStatsService.Row r = rows.get(0);
        assertEquals("DEPOSIT", r.kind());
        assertEquals(7, r.total());
        assertEquals(2, r.success());
        assertEquals(3, r.failed());
        assertEquals(2, r.pending());
        assertEquals(40, r.successRate());
        assertEquals(90L, r.oldestPendingMinutes());
        assertEquals("Request cancelled by user", r.commonFailure());
    }

    @Test
    void aProviderWithNothingFinishedHasNoRateAndOneWithNothingIsLeftOut() {
        List<ProviderStatsService.Row> rows = ProviderStatsService.summarize(List.of(),
                List.of(withdrawal("STRIPE", DisbursementStatus.PENDING, 15)), NOW);
        assertEquals(1, rows.size());
        assertEquals("WITHDRAWAL", rows.get(0).kind());
        assertNull(rows.get(0).successRate());
        assertNull(rows.get(0).commonFailure());
        assertEquals(15L, rows.get(0).oldestPendingMinutes());
    }

    @Test
    void rowsFollowTheProviderOrderDepositsFirst() {
        List<ProviderStatsService.Row> rows = ProviderStatsService.summarize(
                List.of(deposit("PAYPAL", DepositStatus.SUCCESS, 1, null), deposit("MPESA", DepositStatus.SUCCESS, 1, null)),
                List.of(withdrawal("MPESA", DisbursementStatus.SUCCESS, 1)), NOW);
        assertEquals("MPESA/DEPOSIT", rows.get(0).provider() + "/" + rows.get(0).kind());
        assertEquals("MPESA/WITHDRAWAL", rows.get(1).provider() + "/" + rows.get(1).kind());
        assertEquals("PAYPAL/DEPOSIT", rows.get(2).provider() + "/" + rows.get(2).kind());
    }
}
