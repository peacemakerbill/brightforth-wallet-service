package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class MoneyTest {
    @Test
    void convertsShillingsToCents() {
        assertEquals(10000L, Money.cents("100"));
        assertEquals(10050L, Money.cents("100.5"));
        assertEquals(10000L, Money.cents("100.00"));
    }

    @Test
    void refusesWhatIsNotAnAmount() {
        assertNull(Money.cents("0"));
        assertNull(Money.cents("-5"));
        assertNull(Money.cents("1.234"));
        assertNull(Money.cents("abc"));
        assertNull(Money.cents(null));
    }
}
