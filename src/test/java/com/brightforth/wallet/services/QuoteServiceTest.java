package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.repositories.WalletRepository;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class QuoteServiceTest {

    private QuoteService service;

    @BeforeEach
    void setUp() {
        Wallet wallet = new Wallet();
        wallet.setAccountNumber("a@example.com");
        wallet.setBalance(new BigDecimal("100"));
        WalletRepository wallets = mock(WalletRepository.class);
        when(wallets.findByAccountNumber("a@example.com")).thenReturn(Optional.of(wallet));
        CommissionService commission = mock(CommissionService.class);
        when(commission.calculateGatewayCommission(new BigDecimal("100"))).thenReturn(new BigDecimal("1.50"));
        when(commission.calculateInternalTransferCommission(new BigDecimal("10"))).thenReturn(new BigDecimal("0.10"));
        ExchangeRateService rates = mock(ExchangeRateService.class);
        when(rates.convert(any(BigDecimal.class), anyString(), anyString())).thenAnswer(i -> i.getArgument(0));
        when(rates.getRate(anyString(), anyString())).thenReturn(BigDecimal.ONE);
        service = new QuoteService(wallets, commission, rates);
    }

    @Test
    void aWithdrawalAddsTheFeeOnTopAndSaysWhenTheBalanceIsNotEnough() {
        QuoteService.Quote q = service.quote("a@example.com", "withdrawal", "paypal", new BigDecimal("100"), "USD");
        assertEquals(0, new BigDecimal("1.50").compareTo(q.fee()));
        assertEquals(0, new BigDecimal("101.50").compareTo(q.totalUsd()));
        assertFalse(q.enoughBalance());
    }

    @Test
    void aTransferShowsItsFeeAndInstantArrival() {
        QuoteService.Quote q = service.quote("a@example.com", "TRANSFER", null, new BigDecimal("10"), "USD");
        assertEquals(0, new BigDecimal("10.10").compareTo(q.totalUsd()));
        assertTrue(q.enoughBalance());
        assertEquals("Instant", q.arrival());
    }

    @Test
    void aDepositHasNoFeeFromUs() {
        QuoteService.Quote q = service.quote("a@example.com", "DEPOSIT", "STRIPE", new BigDecimal("25"), "USD");
        assertEquals(0, BigDecimal.ZERO.compareTo(q.fee()));
        assertEquals(0, new BigDecimal("25").compareTo(q.totalUsd()));
    }

    @Test
    void badInputIsRefusedWithAClearMessage() {
        assertThrows(IllegalArgumentException.class, () -> service.quote("a@example.com", "DEPOSIT", "STRIPE", BigDecimal.ZERO, "USD"));
        assertThrows(IllegalArgumentException.class, () -> service.quote("a@example.com", "DEPOSIT", "NOPE", BigDecimal.ONE, "USD"));
        assertThrows(IllegalArgumentException.class, () -> service.quote("a@example.com", "SWAP", "STRIPE", BigDecimal.ONE, "USD"));
    }
}
