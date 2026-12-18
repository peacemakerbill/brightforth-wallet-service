package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.SpendingLimit;
import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.models.enums.TransactionType;
import com.brightforth.wallet.repositories.SpendingLimitRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class LimitServiceTest {

    private WalletRepository wallets;
    private SpendingLimitRepository mine;
    private MongoTemplate mongo;
    private PendingWithdrawals pending;
    private QuoteService quotes;
    private NotificationService notifications;
    private LimitService service;
    private final List<Transaction> last24h = new ArrayList<>();

    private static Transaction tx(TransactionType type, TransactionStatus status, String amount) {
        Transaction t = new Transaction();
        t.setType(type);
        t.setStatus(status);
        t.setAmount(new BigDecimal(amount));
        return t;
    }

    private QuoteService.Quote costing(String totalUsd) {
        BigDecimal total = new BigDecimal(totalUsd);
        return new QuoteService.Quote("TRANSFER", "WALLET", total, "USD", total, "USD", BigDecimal.ZERO, "USD",
                BigDecimal.ZERO, total, BigDecimal.ONE, "Instant", true, new BigDecimal("100000"), "");
    }

    @BeforeEach
    void setUp() {
        wallets = mock(WalletRepository.class);
        mine = mock(SpendingLimitRepository.class);
        mongo = mock(MongoTemplate.class);
        pending = mock(PendingWithdrawals.class);
        quotes = mock(QuoteService.class);
        notifications = mock(NotificationService.class);
        Wallet wallet = new Wallet();
        wallet.setId("w1");
        wallet.setUserId("u1");
        when(wallets.findByAccountNumber("u1@example.com")).thenReturn(Optional.of(wallet));
        when(mine.findByUserId("u1")).thenReturn(Optional.empty());
        when(mine.save(any(SpendingLimit.class))).thenAnswer(i -> i.getArgument(0));
        when(pending.reservedUsd("w1")).thenReturn(BigDecimal.ZERO);
        when(mongo.find(any(Query.class), eq(Transaction.class))).thenReturn(last24h);
        service = new LimitService(wallets, mine, mongo, pending, quotes, notifications,
                new BigDecimal("2000"), new BigDecimal("5000"));
    }

    @Test
    void whatLeftTheWalletCountsAndWhatCameInDoesNot() {
        last24h.add(tx(TransactionType.DISBURSEMENT, TransactionStatus.COMPLETED, "-300.00"));
        last24h.add(tx(TransactionType.TRANSFER, TransactionStatus.COMPLETED, "-100.50"));
        last24h.add(tx(TransactionType.TRANSFER, TransactionStatus.COMPLETED, "80.00"));
        last24h.add(tx(TransactionType.DEPOSIT, TransactionStatus.COMPLETED, "900.00"));
        last24h.add(tx(TransactionType.DISBURSEMENT, TransactionStatus.FAILED, "-50.00"));
        last24h.add(tx(TransactionType.PAYMENT, TransactionStatus.COMPLETED, "25.00"));
        when(pending.reservedUsd("w1")).thenReturn(new BigDecimal("40"));
        LimitService.Limits l = service.limits("u1@example.com");
        assertEquals(new BigDecimal("440.50"), l.spentUsd());
        assertEquals(new BigDecimal("4559.50"), l.leftUsd());
        assertEquals(new BigDecimal("5000.00"), l.dailyUsd());
        assertNull(l.myDailyUsd());
    }

    @Test
    void aPersonalLimitLowersTheDailyAllowanceButNeverRaisesItAbovePlatform() {
        SpendingLimit own = new SpendingLimit();
        own.setDailyUsd(new BigDecimal("300"));
        when(mine.findByUserId("u1")).thenReturn(Optional.of(own));
        assertEquals(new BigDecimal("300.00"), service.limits("u1@example.com").dailyUsd());
        own.setDailyUsd(new BigDecimal("9000"));
        assertEquals(new BigDecimal("5000.00"), service.limits("u1@example.com").dailyUsd());
    }

    @Test
    void settingTheLimitIsValidatedSavedAndAnnounced() {
        service.setDaily("u1", "u1@example.com", new BigDecimal("250"));
        ArgumentCaptor<SpendingLimit> saved = ArgumentCaptor.forClass(SpendingLimit.class);
        verify(mine).save(saved.capture());
        assertEquals(new BigDecimal("250.00"), saved.getValue().getDailyUsd());
        assertEquals("u1", saved.getValue().getUserId());
        verify(notifications).add(eq("u1"), eq("LIMIT"), any(String.class), any(String.class));
        assertThrows(IllegalArgumentException.class, () -> service.setDaily("u1", "u1@example.com", new BigDecimal("0.50")));
        assertThrows(IllegalArgumentException.class, () -> service.setDaily("u1", "u1@example.com", new BigDecimal("5000.01")));
    }

    @Test
    void aPaymentOverThePerPaymentLimitIsRefusedWithTheNumbers() {
        when(quotes.quote(any(), any(), any(), any(), any())).thenReturn(costing("2000.01"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> service.check("u1@example.com", "TRANSFER", "WALLET", new BigDecimal("2000"), "USD"));
        assertTrue(e.getMessage().contains("USD 2000.00 for a single payment"));
    }

    @Test
    void aPaymentOverTheDailyAllowanceSaysWhatIsLeft() {
        last24h.add(tx(TransactionType.DISBURSEMENT, TransactionStatus.COMPLETED, "-4900.00"));
        when(quotes.quote(any(), any(), any(), any(), any())).thenReturn(costing("150"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> service.check("u1@example.com", "WITHDRAWAL", "MPESA", new BigDecimal("150"), "USD"));
        assertTrue(e.getMessage().contains("USD 100.00 is left"), e.getMessage());
        when(quotes.quote(any(), any(), any(), any(), any())).thenReturn(costing("100"));
        service.check("u1@example.com", "WITHDRAWAL", "MPESA", new BigDecimal("100"), "USD");
    }

    @Test
    void anUnstatedCurrencyForAMobileMoneyWithdrawalMeansShillings() {
        when(quotes.quote(any(), any(), any(), any(), any())).thenReturn(costing("5"));
        service.check("u1@example.com", "WITHDRAWAL", null, new BigDecimal("650"), null);
        verify(quotes).quote("u1@example.com", "WITHDRAWAL", "MPESA", new BigDecimal("650"), "KES");
    }
}
