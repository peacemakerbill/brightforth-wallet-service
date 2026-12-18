package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.PaymentRequest;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.dto.TransferRequest;
import com.brightforth.wallet.repositories.PaymentRequestRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import com.mongodb.client.result.UpdateResult;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

class PaymentRequestServiceTest {

    private PaymentRequestRepository requests;
    private WalletRepository wallets;
    private TransferService transfers;
    private MongoTemplate mongo;
    private LimitService limits;
    private NotificationService notifications;
    private UpdateResult one;
    private UpdateResult none;
    private PaymentRequestService service;

    private PaymentRequest open(String payer) {
        PaymentRequest r = new PaymentRequest();
        r.setId("r1");
        r.setCode("ABCDEFGHJK");
        r.setRequesterUserId("asker");
        r.setRequesterEmail("asker@example.com");
        r.setPayerEmail(payer);
        r.setAmount(new BigDecimal("12.50"));
        r.setStatus(PaymentRequest.OPEN);
        r.setCreatedAt(LocalDateTime.now());
        r.setExpiresAt(LocalDateTime.now().plusDays(3));
        return r;
    }

    @BeforeEach
    void setUp() {
        requests = mock(PaymentRequestRepository.class);
        wallets = mock(WalletRepository.class);
        transfers = mock(TransferService.class);
        mongo = mock(MongoTemplate.class);
        limits = mock(LimitService.class);
        notifications = mock(NotificationService.class);
        one = mock(UpdateResult.class);
        none = mock(UpdateResult.class);
        when(one.getModifiedCount()).thenReturn(1L);
        when(none.getModifiedCount()).thenReturn(0L);
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(PaymentRequest.class))).thenReturn(one);
        when(wallets.findByUserId("asker")).thenReturn(Optional.of(new Wallet()));
        when(requests.save(any(PaymentRequest.class))).thenAnswer(i -> i.getArgument(0));
        when(requests.findByRequesterUserIdOrderByCreatedAtDesc("asker")).thenReturn(List.of());
        service = new PaymentRequestService(requests, wallets, transfers, mongo, limits, notifications);
    }

    @Test
    void aNewRequestGetsATenCharacterCodeAndAWeek() {
        PaymentRequestService.View v = service.create("asker", "asker@example.com", new BigDecimal("12.5"), " Dinner ", null);
        assertEquals(10, v.code().length());
        assertEquals("Dinner", v.note());
        assertEquals("OPEN", v.status());
        assertTrue(v.expiresAt().isAfter(LocalDateTime.now().plusDays(6)));
    }

    @Test
    void badRequestsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> service.create("asker", "asker@example.com", new BigDecimal("0.10"), null, null));
        assertThrows(IllegalArgumentException.class, () -> service.create("asker", "asker@example.com", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.create("asker", "asker@example.com", BigDecimal.TEN, null, "asker@example.com"));
        assertThrows(IllegalArgumentException.class, () -> service.create("asker", "asker@example.com", BigDecimal.TEN, "x".repeat(141), null));
    }

    @Test
    void payingMakesOneTransferWithTheCodeAsItsReference() {
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(open(null)));
        when(requests.findByCode("abcdefghjk")).thenReturn(Optional.of(open(null)));
        service.pay("payer", "payer@example.com", "abcdefghjk");
        ArgumentCaptor<TransferRequest> sent = ArgumentCaptor.forClass(TransferRequest.class);
        verify(transfers).transfer(eq("payer"), sent.capture());
        assertEquals("REQ-ABCDEFGHJK", sent.getValue().getReference());
        assertEquals("asker@example.com", sent.getValue().getRecipientAccountNumber());
        assertEquals(0, new BigDecimal("12.50").compareTo(sent.getValue().getAmount()));
    }

    @Test
    void youCannotPayYourOwnRequestOrOneMadeForSomeoneElse() {
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(open("someone@example.com")));
        assertThrows(IllegalArgumentException.class, () -> service.pay("asker", "asker@example.com", "ABCDEFGHJK"));
        assertThrows(IllegalArgumentException.class, () -> service.pay("payer", "payer@example.com", "ABCDEFGHJK"));
        verify(transfers, never()).transfer(any(), any());
    }

    @Test
    void anExpiredRequestIsNotPaid() {
        PaymentRequest old = open(null);
        old.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(old));
        assertThrows(IllegalStateException.class, () -> service.pay("payer", "payer@example.com", "ABCDEFGHJK"));
        verify(transfers, never()).transfer(any(), any());
    }

    @Test
    void aRequestAlreadyBeingPaidIsNotPaidAgain() {
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(open(null)));
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(PaymentRequest.class))).thenReturn(none);
        assertThrows(IllegalStateException.class, () -> service.pay("payer", "payer@example.com", "ABCDEFGHJK"));
        verify(transfers, never()).transfer(any(), any());
    }

    @Test
    void aFailedTransferPutsTheRequestBackOnOpen() {
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(open(null)));
        doThrow(new IllegalStateException("Insufficient funds")).when(transfers).transfer(eq("payer"), any(TransferRequest.class));
        assertThrows(IllegalStateException.class, () -> service.pay("payer", "payer@example.com", "ABCDEFGHJK"));
        verify(mongo, times(2)).updateFirst(any(Query.class), any(Update.class), eq(PaymentRequest.class));
    }

    @Test
    void aPaymentOverALimitLeavesTheRequestOpenAndMovesNothing() {
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(open(null)));
        doThrow(new IllegalStateException("over your daily limit")).when(limits)
                .check(eq("payer@example.com"), eq("TRANSFER"), eq("WALLET"), any(BigDecimal.class), eq("USD"));
        assertThrows(IllegalStateException.class, () -> service.pay("payer", "payer@example.com", "ABCDEFGHJK"));
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(PaymentRequest.class));
        verify(transfers, never()).transfer(any(), any());
    }

    @Test
    void decliningTellsTheAsker() {
        when(requests.findById("r1")).thenReturn(Optional.of(open("payer@example.com")));
        service.decline("payer@example.com", "r1");
        verify(notifications).add(eq("asker"), eq("REQUEST"), eq("Request declined"), any(String.class));
    }

    @Test
    void aRequestMadeForAKnownWalletTellsThatPerson() {
        Wallet payerWallet = new Wallet();
        payerWallet.setUserId("payer");
        when(wallets.findByAccountNumber("payer@example.com")).thenReturn(Optional.of(payerWallet));
        service.create("asker", "asker@example.com", new BigDecimal("12.5"), "Dinner", "payer@example.com");
        verify(notifications).add(eq("payer"), eq("REQUEST"), eq("Payment request"), any(String.class));
    }

    @Test
    void thePublicViewHidesTheEmail() {
        when(requests.findByCode("ABCDEFGHJK")).thenReturn(Optional.of(open(null)));
        assertEquals("a***@example.com", service.lookup("ABCDEFGHJK").requester());
        assertEquals("Someone", PaymentRequestService.mask(null));
    }
}
