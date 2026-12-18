package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.Transaction;
import com.brightforth.wallet.models.Wallet;
import com.brightforth.wallet.models.enums.TransactionStatus;
import com.brightforth.wallet.models.enums.TransactionType;
import com.brightforth.wallet.repositories.TransactionRepository;
import com.brightforth.wallet.repositories.WalletRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class StatementServiceTest {

    private final LocalDateTime now = LocalDateTime.now();
    private StatementService service;

    private Transaction tx(String id, TransactionType type, String amount, TransactionStatus status, int daysAgo) {
        Transaction t = new Transaction();
        t.setId(id);
        t.setUserId("u1");
        t.setType(type);
        t.setAmount(new BigDecimal(amount));
        t.setStatus(status);
        t.setDescription("row " + id);
        t.setReference("ref-" + id);
        t.setCreatedAt(now.minusDays(daysAgo));
        return t;
    }

    @BeforeEach
    void setUp() {
        Wallet wallet = new Wallet();
        wallet.setUserId("u1");
        wallet.setAccountNumber("a@example.com");
        wallet.setBalance(new BigDecimal("100"));
        WalletRepository wallets = mock(WalletRepository.class);
        when(wallets.findByAccountNumber("a@example.com")).thenReturn(Optional.of(wallet));
        TransactionRepository transactions = mock(TransactionRepository.class);
        when(transactions.findByUserIdOrderByCreatedAtDesc("u1")).thenReturn(List.of(
                tx("t3", TransactionType.PAYMENT, "5", TransactionStatus.COMPLETED, 1),
                tx("t2", TransactionType.DEPOSIT, "30", TransactionStatus.COMPLETED, 2),
                tx("t1", TransactionType.DISBURSEMENT, "-20", TransactionStatus.COMPLETED, 3),
                tx("t0", TransactionType.DEPOSIT, "50", TransactionStatus.PENDING, 3)));
        service = new StatementService(wallets, transactions);
    }

    @Test
    void theBalanceAfterEachRowWalksBackFromTheBalanceNow() {
        List<StatementService.Entry> rows = service.search("a@example.com", null, null, null, null, null, 0, 30).items();
        assertEquals(4, rows.size());
        assertEquals(0, new BigDecimal("100").compareTo(rows.get(0).balanceAfter()));
        assertEquals(0, new BigDecimal("105").compareTo(rows.get(1).balanceAfter()));
        assertEquals(0, new BigDecimal("75").compareTo(rows.get(2).balanceAfter()));
        assertNull(rows.get(3).balanceAfter());
        assertEquals("DEBIT", rows.get(0).direction());
        assertEquals("CREDIT", rows.get(1).direction());
    }

    @Test
    void filtersNarrowTheList() {
        assertEquals(2, service.search("a@example.com", "DEPOSIT", null, null, null, null, 0, 30).total());
        assertEquals(1, service.search("a@example.com", "DEPOSIT", "PENDING", null, null, null, 0, 30).total());
        assertEquals(1, service.search("a@example.com", null, null, null, null, "ref-t2", 0, 30).total());
        assertEquals(2, service.search("a@example.com", null, null, now.minusDays(2).toLocalDate(), null, null, 0, 30).total());
    }

    @Test
    void pagesCutTheList() {
        StatementService.HistoryPage first = service.search("a@example.com", null, null, null, null, null, 0, 3);
        assertEquals(3, first.items().size());
        assertTrue(first.hasMore());
        StatementService.HistoryPage second = service.search("a@example.com", null, null, null, null, null, 1, 3);
        assertEquals(1, second.items().size());
    }

    @Test
    void aReceiptIsFoundOnlyInTheCallersOwnWallet() {
        assertEquals("t2", service.receipt("a@example.com", "t2").id());
        assertThrows(ResponseStatusException.class, () -> service.receipt("a@example.com", "someone-elses"));
    }

    @Test
    void aStatementHasAnExactOpeningAndClosingBalance() {
        StatementService.Statement s = service.statement("a@example.com", now.minusDays(2).toLocalDate(), LocalDate.now());
        assertEquals(0, new BigDecimal("75").compareTo(s.openingBalance()));
        assertEquals(0, new BigDecimal("100").compareTo(s.closingBalance()));
        assertEquals(0, new BigDecimal("30").compareTo(s.totalCredits()));
        assertEquals(0, new BigDecimal("5").compareTo(s.totalDebits()));
        assertEquals("t2", s.entries().get(0).id());
        assertEquals("t3", s.entries().get(1).id());
    }

    @Test
    void anEarlierStatementClosesWhereTheLaterOneOpens() {
        StatementService.Statement earlier = service.statement("a@example.com", now.minusDays(5).toLocalDate(), now.minusDays(2).toLocalDate());
        StatementService.Statement later = service.statement("a@example.com", now.minusDays(1).toLocalDate(), LocalDate.now());
        assertEquals(0, earlier.closingBalance().compareTo(later.openingBalance()));
    }

    @Test
    void theCsvKeepsTextThatLooksLikeAFormulaFromRunning() {
        Transaction t = tx("t9", TransactionType.DEPOSIT, "1", TransactionStatus.COMPLETED, 0);
        t.setDescription("=HYPERLINK(\"x\")");
        StatementService.Entry e = new StatementService.Entry("t9", "DEPOSIT", "COMPLETED", BigDecimal.ONE, "CREDIT", "USD",
                t.getDescription(), "r", null, now, BigDecimal.TEN);
        String csv = service.csv(new StatementService.Statement("a", LocalDate.now(), LocalDate.now(), BigDecimal.ZERO,
                BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ZERO, 1, List.of(e)));
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"x\"\")\""), csv);
    }
}
