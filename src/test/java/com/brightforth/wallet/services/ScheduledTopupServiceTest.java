package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.ScheduledTopup;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.DepositRequest;
import com.brightforth.wallet.models.dto.PaymentResponse;
import com.brightforth.wallet.repositories.ScheduledTopupRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import com.mongodb.client.result.UpdateResult;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class ScheduledTopupServiceTest {

    private ScheduledTopupRepository topups;
    private WalletRepository wallets;
    private StripeDepositService stripe;
    private ProviderAvailabilityService availability;
    private MongoTemplate mongo;
    private NotificationService notifications;
    private UpdateResult one;
    private Wallet wallet;
    private ScheduledTopupService service;

    private ScheduledTopup due(int failures) {
        ScheduledTopup t = new ScheduledTopup();
        t.setId("t1");
        t.setUserId("u1");
        t.setEmail("u1@example.com");
        t.setAmount(new BigDecimal("20.00"));
        t.setFrequency("WEEKLY");
        t.setNextRunAt(LocalDateTime.now().minusMinutes(5));
        t.setFailures(failures);
        t.setActive(true);
        return t;
    }

    @BeforeEach
    void setUp() {
        topups = mock(ScheduledTopupRepository.class);
        wallets = mock(WalletRepository.class);
        stripe = mock(StripeDepositService.class);
        availability = mock(ProviderAvailabilityService.class);
        mongo = mock(MongoTemplate.class);
        notifications = mock(NotificationService.class);
        one = mock(UpdateResult.class);
        when(one.getModifiedCount()).thenReturn(1L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(ScheduledTopup.class))).thenReturn(one);
        wallet = new Wallet();
        wallet.setUserId("u1");
        wallet.setStripeDefaultPaymentMethodId("pm_1");
        when(wallets.findByUserId("u1")).thenReturn(Optional.of(wallet));
        when(availability.current()).thenReturn(new ProviderAvailabilityService.Availability(true, true, List.of()));
        when(topups.findByUserIdOrderByCreatedAtDesc("u1")).thenReturn(List.of());
        when(topups.save(any(ScheduledTopup.class))).thenAnswer(i -> i.getArgument(0));
        service = new ScheduledTopupService(topups, wallets, stripe, availability, mongo, notifications);
    }

    @Test
    void theNextRunIsTheFirstWholePeriodAfterNow() {
        LocalDateTime start = LocalDateTime.of(2026, 1, 1, 10, 0);
        assertEquals(LocalDateTime.of(2026, 1, 22, 10, 0),
                ScheduledTopupService.nextAfter(start, LocalDateTime.of(2026, 1, 20, 9, 0), "WEEKLY"));
        assertEquals(LocalDateTime.of(2026, 3, 15, 10, 0),
                ScheduledTopupService.nextAfter(LocalDateTime.of(2026, 1, 15, 10, 0), LocalDateTime.of(2026, 3, 1, 0, 0), "MONTHLY"));
    }

    @Test
    void aTopUpNeedsASavedCardAndSensibleNumbers() {
        assertThrows(IllegalArgumentException.class, () -> service.create("u1", "u1@example.com", new BigDecimal("0.5"), "WEEKLY"));
        assertThrows(IllegalArgumentException.class, () -> service.create("u1", "u1@example.com", new BigDecimal("501"), "WEEKLY"));
        assertThrows(IllegalArgumentException.class, () -> service.create("u1", "u1@example.com", BigDecimal.TEN, "DAILY"));
        wallet.setStripeDefaultPaymentMethodId(null);
        assertThrows(IllegalArgumentException.class, () -> service.create("u1", "u1@example.com", BigDecimal.TEN, "WEEKLY"));
    }

    @Test
    void theFirstChargeIsADayAway() {
        ScheduledTopupService.View v = service.create("u1", "u1@example.com", new BigDecimal("20"), "monthly");
        assertEquals("MONTHLY", v.frequency());
        assertTrue(v.nextRunAt().isAfter(LocalDateTime.now().plusHours(23)));
        assertTrue(v.active());
    }

    @Test
    void aSuccessfulRunChargesTheCardOnceAndClearsTheFailures() {
        when(stripe.initiateStripeDeposit(eq("u1"), eq("u1@example.com"), any(DepositRequest.class), eq(wallet), any(String.class)))
                .thenReturn(new PaymentResponse(true, "pi_1", "Deposit successful (charged saved card)."));
        service.runOne(due(2), LocalDateTime.now());
        ArgumentCaptor<Update> updates = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).updateFirst(any(Query.class), updates.capture(), eq(ScheduledTopup.class));
        Document set = (Document) updates.getAllValues().get(1).getUpdateObject().get("$set");
        assertEquals("OK", set.get("lastResult"));
        assertEquals(0, set.get("failures"));
    }

    @Test
    void theThirdFailureInARowPausesTheTopUp() {
        when(stripe.initiateStripeDeposit(any(), any(), any(DepositRequest.class), any(Wallet.class), any(String.class)))
                .thenThrow(new IllegalStateException("Your card was declined."));
        service.runOne(due(2), LocalDateTime.now());
        ArgumentCaptor<Update> updates = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).updateFirst(any(Query.class), updates.capture(), eq(ScheduledTopup.class));
        Document set = (Document) updates.getAllValues().get(1).getUpdateObject().get("$set");
        assertEquals("FAILED", set.get("lastResult"));
        assertEquals(3, set.get("failures"));
        assertEquals(false, set.get("active"));
        verify(notifications).add(eq("u1"), eq("TOPUP"), eq("Top-up paused"), any(String.class));
    }

    @Test
    void aSuccessfulRunTellsThePerson() {
        when(stripe.initiateStripeDeposit(any(), any(), any(DepositRequest.class), any(Wallet.class), any(String.class)))
                .thenReturn(new PaymentResponse(true, "pi_1", "Deposit successful (charged saved card)."));
        service.runOne(due(0), LocalDateTime.now());
        verify(notifications).add(eq("u1"), eq("TOPUP"), eq("Top-up added"), any(String.class));
    }

    @Test
    void aCardThatNeedsApprovalCountsAsAFailureNotAPayment() {
        when(stripe.initiateStripeDeposit(any(), any(), any(DepositRequest.class), any(Wallet.class), any(String.class)))
                .thenReturn(new PaymentResponse(true, "secret", "Stripe PaymentIntent created. Use the client_secret to confirm payment."));
        service.runOne(due(0), LocalDateTime.now());
        ArgumentCaptor<Update> updates = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).updateFirst(any(Query.class), updates.capture(), eq(ScheduledTopup.class));
        Document set = (Document) updates.getAllValues().get(1).getUpdateObject().get("$set");
        assertEquals("FAILED", set.get("lastResult"));
        assertFalse(set.containsKey("active"));
    }

    @Test
    void aRunAnotherServerAlreadyClaimedChargesNothing() {
        UpdateResult none = mock(UpdateResult.class);
        when(none.getModifiedCount()).thenReturn(0L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(ScheduledTopup.class))).thenReturn(none);
        service.runOne(due(0), LocalDateTime.now());
        verifyNoInteractions(stripe);
    }

    @Test
    void switchedOffDepositsStopTheChargeButNotTheSchedule() {
        when(availability.current()).thenReturn(new ProviderAvailabilityService.Availability(false, true, List.of()));
        service.runOne(due(0), LocalDateTime.now());
        verify(stripe, never()).initiateStripeDeposit(any(), any(), any(), any(), any());
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(ScheduledTopup.class));
    }
}
