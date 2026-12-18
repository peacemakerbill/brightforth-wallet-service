package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.exceptions.WalletNotFoundException;
import com.brightforth.wallet.models.AdjustmentRequest;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.ManualAdjustmentRequest;
import com.brightforth.wallet.models.dto.PaymentResponse;
import com.brightforth.wallet.repositories.AdjustmentRequestRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import com.mongodb.client.result.UpdateResult;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class AdjustmentApprovalServiceTest {

    private AdjustmentRequestRepository requests;
    private WalletRepository wallets;
    private AdminWalletService adminWalletService;
    private MongoTemplate mongo;
    private NotificationService notifications;
    private AdjustmentApprovalService service;

    @BeforeEach
    void setUp() {
        requests = mock(AdjustmentRequestRepository.class);
        wallets = mock(WalletRepository.class);
        adminWalletService = mock(AdminWalletService.class);
        mongo = mock(MongoTemplate.class);
        notifications = mock(NotificationService.class);
        service = new AdjustmentApprovalService(requests, wallets, adminWalletService, mongo, notifications, new BigDecimal("100"));
        when(requests.save(any(AdjustmentRequest.class))).thenAnswer(i -> {
            AdjustmentRequest r = i.getArgument(0);
            r.setId("r1");
            return r;
        });
    }

    private static Wallet wallet() {
        Wallet w = new Wallet();
        w.setUserId("u1");
        w.setAccountNumber("ann@x.com");
        return w;
    }

    private static AdjustmentRequest waiting(String type) {
        AdjustmentRequest r = new AdjustmentRequest();
        r.setId("r1");
        r.setUserId("u1");
        r.setAccountNumber("ann@x.com");
        r.setType(type);
        r.setAmount(new BigDecimal("250.00"));
        r.setReason("Duplicate charge on 14 Dec");
        r.setStatus(AdjustmentRequest.PENDING);
        r.setRequestedBy("alice@staff");
        return r;
    }

    private void moved(long modified) {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(AdjustmentRequest.class)))
                .thenReturn(UpdateResult.acknowledged(modified, modified, null));
    }

    @Test
    void theDirectLimitIsInclusive() {
        service.requireDirectAllowed(new BigDecimal("100"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.requireDirectAllowed(new BigDecimal("100.01")));
        assertTrue(e.getMessage().contains("needs a second person"));
    }

    @Test
    void aRequestNeedsAKnownTypeAnAmountAndARealReason() {
        assertThrows(IllegalArgumentException.class, () -> service.create("a", "ann@x.com", "REFUND", BigDecimal.TEN, "a good enough reason"));
        assertThrows(IllegalArgumentException.class, () -> service.create("a", "ann@x.com", "CREDIT", BigDecimal.ZERO, "a good enough reason"));
        assertThrows(IllegalArgumentException.class, () -> service.create("a", "ann@x.com", "CREDIT", new BigDecimal("100000.01"), "a good enough reason"));
        assertThrows(IllegalArgumentException.class, () -> service.create("a", "ann@x.com", "CREDIT", BigDecimal.TEN, "short"));
        verify(requests, never()).save(any(AdjustmentRequest.class));
    }

    @Test
    void aRequestForAnUnknownWalletIsRefused() {
        when(wallets.findByAccountNumber("nobody@x.com")).thenReturn(Optional.empty());
        assertThrows(WalletNotFoundException.class, () -> service.create("a", "nobody@x.com", "credit", BigDecimal.TEN, "a good enough reason"));
    }

    @Test
    void aRequestIsSavedAsWaitingWithTheAmountRounded() {
        when(wallets.findByAccountNumber("ann@x.com")).thenReturn(Optional.of(wallet()));
        AdjustmentApprovalService.View view = service.create("alice@staff", "ann@x.com", "credit", new BigDecimal("250.456"), "Duplicate charge on 14 Dec");
        assertEquals("CREDIT", view.type());
        assertEquals(new BigDecimal("250.46"), view.amount());
        assertEquals(AdjustmentRequest.PENDING, view.status());
        assertEquals("alice@staff", view.requestedBy());
    }

    @Test
    void thePersonWhoAskedCannotApproveInAnyCase() {
        when(requests.findById("r1")).thenReturn(Optional.of(waiting("CREDIT")));
        assertThrows(IllegalStateException.class, () -> service.approve("ALICE@staff", "r1"));
        verify(adminWalletService, never()).creditWallet(any(), any(), any());
    }

    @Test
    void aRequestThatIsNotWaitingAnyMoreChangesNothing() {
        when(requests.findById("r1")).thenReturn(Optional.of(waiting("CREDIT")));
        moved(0);
        assertThrows(IllegalStateException.class, () -> service.approve("bob@staff", "r1"));
        verify(adminWalletService, never()).creditWallet(any(), any(), any());
    }

    @Test
    void anApprovalCreditsTheWalletNamingBothPeopleAndTellsTheOwner() {
        when(requests.findById("r1")).thenReturn(Optional.of(waiting("CREDIT")));
        moved(1);
        when(adminWalletService.creditWallet(eq("u1"), any(ManualAdjustmentRequest.class), any())).thenReturn(new PaymentResponse(true, "TX-1", "ok"));
        service.approve("bob@staff", "r1");
        ArgumentCaptor<ManualAdjustmentRequest> body = ArgumentCaptor.forClass(ManualAdjustmentRequest.class);
        verify(adminWalletService).creditWallet(eq("u1"), body.capture(), eq("alice@staff asked, bob@staff approved"));
        assertEquals(new BigDecimal("250.00"), body.getValue().getAmount());
        assertTrue(body.getValue().getReason().contains("request r1"));
        verify(notifications).add(eq("u1"), eq("MONEY_IN"), any(), any());
    }

    @Test
    void aDebitThatCannotBeAppliedIsMarkedFailedAndTheOwnerIsNotTold() {
        when(requests.findById("r1")).thenReturn(Optional.of(waiting("DEBIT")));
        moved(1);
        when(adminWalletService.debitWallet(eq("u1"), any(ManualAdjustmentRequest.class), any())).thenThrow(new IllegalStateException("Insufficient balance"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.approve("bob@staff", "r1"));
        assertTrue(e.getMessage().contains("nothing changed"));
        assertTrue(e.getMessage().contains("Insufficient balance"));
        verify(notifications, never()).add(any(), any(), any(), any());
    }

    @Test
    void rejectingNeedsAReason() {
        when(requests.findById("r1")).thenReturn(Optional.of(waiting("CREDIT")));
        assertThrows(IllegalArgumentException.class, () -> service.reject("bob@staff", "r1", "  "));
        moved(1);
        service.reject("bob@staff", "r1", "Raised by mistake");
        moved(0);
        assertThrows(IllegalStateException.class, () -> service.reject("bob@staff", "r1", "Raised by mistake"));
    }
}
