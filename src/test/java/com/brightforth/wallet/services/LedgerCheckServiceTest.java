package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.TransactionType;
import com.brightforth.wallet.repositories.WalletRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class LedgerCheckServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 10, 0);

    private static Wallet wallet(String user, String account, String balance) {
        Wallet w = new Wallet();
        w.setUserId(user);
        w.setAccountNumber(account);
        w.setBalance(new BigDecimal(balance));
        return w;
    }

    private static Transaction tx(String user, TransactionType type, String amount) {
        Transaction t = new Transaction();
        t.setUserId(user);
        t.setType(type);
        t.setAmount(new BigDecimal(amount));
        return t;
    }

    @Test
    void aWalletThatAddsUpIsNotListed() {
        LedgerCheckService.Result r = LedgerCheckService.compare(Map.of("u1", new BigDecimal("75.50")),
                List.of(wallet("u1", "a@x.com", "75.50")), 3, NOW);
        assertEquals(0, r.mismatches());
        assertTrue(r.items().isEmpty());
    }

    @Test
    void aDifferenceIsListedWithTheLargestFirst() {
        LedgerCheckService.Result r = LedgerCheckService.compare(
                Map.of("u1", new BigDecimal("10"), "u2", new BigDecimal("10")),
                List.of(wallet("u1", "small@x.com", "12.00"), wallet("u2", "big@x.com", "-40.00"), wallet("u3", "none@x.com", "0")),
                2, NOW);
        assertEquals(2, r.mismatches());
        assertEquals(1, r.negative());
        assertEquals("big@x.com", r.items().get(0).accountNumber());
        assertEquals(new BigDecimal("-50.00"), r.items().get(0).difference());
        assertEquals(new BigDecimal("2.00"), r.items().get(1).difference());
    }

    @Test
    void aWalletWithNoTransactionsAndMoneyInItDoesNotAddUp() {
        LedgerCheckService.Result r = LedgerCheckService.compare(Map.of(), List.of(wallet("u1", "a@x.com", "5.00")), 0, NOW);
        assertEquals(1, r.mismatches());
        assertEquals(new BigDecimal("5.00"), r.items().get(0).difference());
    }

    @Test
    void aCentOfRoundingIsTolerated() {
        LedgerCheckService.Result r = LedgerCheckService.compare(Map.of("u1", new BigDecimal("10.004")),
                List.of(wallet("u1", "a@x.com", "10.00")), 1, NOW);
        assertEquals(0, r.mismatches());
    }

    @Test
    void theRunSumsFinishedTransactionsWithTheirSigns() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        WalletRepository wallets = mock(WalletRepository.class);
        when(mongo.find(any(Query.class), eq(Transaction.class))).thenReturn(List.of(
                tx("u1", TransactionType.DEPOSIT, "100.00"),
                tx("u1", TransactionType.DISBURSEMENT, "30.00"),
                tx("u1", TransactionType.TRANSFER, "-20.00")));
        when(wallets.findAll()).thenReturn(List.of(wallet("u1", "a@x.com", "50.00")));
        LedgerCheckService service = new LedgerCheckService(mongo, wallets);
        LedgerCheckService.Result r = service.run();
        assertEquals(3, r.transactions());
        assertEquals(0, r.mismatches());
        assertEquals(r, service.last().orElseThrow());
    }
}
