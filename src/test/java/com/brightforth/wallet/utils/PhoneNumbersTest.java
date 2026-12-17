package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PhoneNumbersTest {
    @Test
    void acceptsTheUsualForms() {
        assertEquals("254712345678", PhoneNumbers.normalize("0712345678"));
        assertEquals("254712345678", PhoneNumbers.normalize("+254 712-345-678"));
        assertEquals("254112345678", PhoneNumbers.normalize("0112345678"));
        assertEquals("254712345678", PhoneNumbers.normalize("712345678"));
    }

    @Test
    void refusesWhatIsNotAKenyanMobile() {
        assertNull(PhoneNumbers.normalize("0212345678"));
        assertNull(PhoneNumbers.normalize("12345"));
        assertNull(PhoneNumbers.normalize(null));
    }

    @Test
    void masksTheMiddle() {
        assertEquals("254712****78", PhoneNumbers.mask("254712345678"));
    }
}
