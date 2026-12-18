package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.AdjustmentRequest;
import com.brightforth.wallet.models.Deposit;
import com.brightforth.wallet.models.Disbursement;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.GatewayBalanceSnapshotResponse;
import com.brightforth.wallet.repositories.AdjustmentRequestRepository;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class AdminAlertServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    private MongoTemplate mongo;
    private AdjustmentRequestRepository adjustments;
    private GatewayBalanceSnapshotService snapshots;
    private LedgerCheckService ledger;
    private AdminAlertService service;

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        adjustments = mock(AdjustmentRequestRepository.class);
        snapshots = mock(GatewayBalanceSnapshotService.class);
        ledger = mock(LedgerCheckService.class);
        service = new AdminAlertService(mongo, adjustments, snapshots, ledger, 60);
    }

    private static GatewayBalanceSnapshotResponse snapshot(String provider, String status, String message, LocalDateTime at) {
        GatewayBalanceSnapshotResponse s = new GatewayBalanceSnapshotResponse();
        s.setProvider(provider);
        s.setStatus(status);
        s.setMessage(message);
        s.setLastUpdated(at);
        return s;
    }

    @Test
    void nothingToActOnGivesAnEmptyList() {
        assertTrue(service.current(NOW).isEmpty());
    }

    @Test
    void stuckPaymentsAndWaitingAdjustmentsAreReportedWithTheirCounts() {
        when(mongo.count(any(Query.class), eq(Deposit.class))).thenReturn(2L);
        when(mongo.count(any(Query.class), eq(Disbursement.class))).thenReturn(1L);
        when(adjustments.countByStatus(AdjustmentRequest.PENDING)).thenReturn(1L);
        List<AdminAlertService.Alert> alerts = service.current(NOW);
        assertEquals(3, alerts.size());
        assertEquals("STUCK_DEPOSITS", alerts.get(0).kind());
        assertEquals("WARNING", alerts.get(0).severity());
        assertTrue(alerts.get(0).title().startsWith("2 deposits waiting"));
        assertTrue(alerts.get(1).title().startsWith("1 withdrawal waiting"));
        assertEquals("ADJUSTMENTS_WAITING", alerts.get(2).kind());
    }

    @Test
    void frozenWalletsAreCounted() {
        when(mongo.count(any(Query.class), eq(Wallet.class))).thenReturn(3L);
        assertEquals("3 wallets are frozen", service.current(NOW).get(0).title());
    }

    @Test
    void aLedgerCheckThatFoundDifferencesIsReported() {
        when(ledger.last()).thenReturn(java.util.Optional.of(
                new LedgerCheckService.Result(NOW, 10, 40, 3, 1, List.of())));
        List<AdminAlertService.Alert> alerts = service.current(NOW);
        assertEquals(2, alerts.size());
        assertEquals("3 wallets do not match their transactions", alerts.get(0).title());
        assertEquals("1 wallet has a negative balance", alerts.get(1).title());
    }

    @Test
    void aCleanLedgerCheckRaisesNothing() {
        when(ledger.last()).thenReturn(java.util.Optional.of(
                new LedgerCheckService.Result(NOW, 10, 40, 0, 0, List.of())));
        assertTrue(service.current(NOW).isEmpty());
    }

    @Test
    void aFailedOrOldGatewayCheckIsReportedButAFreshOneIsNot() {
        when(snapshots.getLatestSavedBalances()).thenReturn(List.of(
                snapshot("STRIPE", "OK", null, NOW.minusHours(30)),
                snapshot("PAYPAL", "ERROR", "Bad keys", null),
                snapshot("MPESA", "OK", null, NOW.minusHours(2))));
        List<AdminAlertService.Alert> alerts = service.current(NOW);
        assertEquals(2, alerts.size());
        assertEquals("GATEWAY_STALE", alerts.get(0).kind());
        assertEquals("GATEWAY_CHECK_FAILED", alerts.get(1).kind());
        assertEquals("Bad keys", alerts.get(1).detail());
    }
}
