package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.brightforth.wallet.models.Payee;
import com.brightforth.wallet.repositories.PayeeRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PayeeServiceTest {

    private PayeeRepository repository;
    private PayeeService service;

    @BeforeEach
    void setUp() {
        repository = mock(PayeeRepository.class);
        when(repository.findByUserIdOrderByCreatedAtDesc("u1")).thenReturn(List.of());
        when(repository.save(any(Payee.class))).thenAnswer(i -> i.getArgument(0));
        service = new PayeeService(repository);
    }

    @Test
    void savesATrimmedWalletRecipient() {
        PayeeService.View v = service.add("u1", "  Mum ", "wallet", Map.of("email", " mum@example.com "));
        assertEquals("Mum", v.name());
        assertEquals("WALLET", v.provider());
        assertEquals("mum@example.com", v.details().get("email"));
    }

    @Test
    void refusesWhatACardOfThatKindCannotHold() {
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", "Mum", "WALLET", Map.of("iban", "x")));
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", "Mum", "WALLET", Map.of("email", "not-an-email")));
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", "Mum", "MPESA", Map.of("email", "a@b.c")));
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", " ", "WALLET", Map.of("email", "a@b.c")));
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", "Mum", "WALLET", Map.of()));
    }

    @Test
    void refusesTheSameNameTwiceForOneKind() {
        Payee existing = new Payee();
        existing.setProvider("WALLET");
        existing.setName("mum");
        when(repository.findByUserIdOrderByCreatedAtDesc("u1")).thenReturn(List.of(existing));
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", "Mum", "WALLET", Map.of("email", "a@b.c")));
        service.add("u1", "Mum", "NOWPAYMENTS", Map.of("destination", "TXabc", "nowPaymentsCurrency", "usdttrc20"));
    }

    @Test
    void stopsAtTheMostARecipientsAPersonMayKeep() {
        List<Payee> full = new ArrayList<>();
        for (int i = 0; i < PayeeService.MOST_PER_PERSON; i++) {
            Payee p = new Payee();
            p.setProvider("WALLET");
            p.setName("p" + i);
            full.add(p);
        }
        when(repository.findByUserIdOrderByCreatedAtDesc("u1")).thenReturn(full);
        assertThrows(IllegalArgumentException.class, () -> service.add("u1", "One more", "WALLET", Map.of("email", "a@b.c")));
    }
}
