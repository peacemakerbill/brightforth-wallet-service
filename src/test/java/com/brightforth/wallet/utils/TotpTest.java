package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class TotpTest {
    /** The ASCII secret 12345678901234567890 that RFC 6238 uses for its SHA-1 test values, written in base32. */
    private static final String SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    @Test
    void matchesTheValuesPublishedInRfc6238() {
        assertEquals("94287082", Totp.code(SECRET, 59, 8));
        assertEquals("07081804", Totp.code(SECRET, 1111111109L, 8));
        assertEquals("14050471", Totp.code(SECRET, 1111111111L, 8));
        assertEquals("89005924", Totp.code(SECRET, 1234567890L, 8));
        assertEquals("69279037", Totp.code(SECRET, 2000000000L, 8));
        assertEquals("65353130", Totp.code(SECRET, 20000000000L, 8));
    }

    @Test
    void sixDigitCodesAreTheLastSixDigitsOfTheLongerOne() {
        assertEquals("287082", Totp.code(SECRET, 59));
        assertEquals("081804", Totp.code(SECRET, 1111111109L));
    }

    @Test
    void aCodeLastsThirtySecondsAndThenChanges() {
        assertEquals(Totp.code(SECRET, 60), Totp.code(SECRET, 89));
        assertNotEquals(Totp.code(SECRET, 89), Totp.code(SECRET, 90));
    }

    @Test
    void theSecretCanBeWrittenTheWayAuthenticatorAppsShowIt() {
        String spaced = "gezd gnbv gy3t qojq gezd gnbv gy3t qojq";
        assertEquals(Totp.code(SECRET, 59), Totp.code(spaced, 59));
        assertEquals(Totp.code(SECRET, 59), Totp.code(SECRET + "====", 59));
    }

    @Test
    void aSecretThatIsNotBase32IsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Totp.code("not*base32!", 59));
        assertThrows(IllegalArgumentException.class, () -> Totp.code("   ", 59));
        assertThrows(IllegalArgumentException.class, () -> Totp.code(null, 59));
    }
}
