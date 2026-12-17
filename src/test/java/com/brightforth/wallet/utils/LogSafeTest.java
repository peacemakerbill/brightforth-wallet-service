package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LogSafeTest {
    @Test
    void secretFieldsAreMasked() {
        String out = LogSafe.body("{\"access_token\":\"abc123def\",\"expires_in\":\"3599\",\"client_secret\":\"s3cr3t\"}");
        assertFalse(out.contains("abc123def"));
        assertFalse(out.contains("s3cr3t"));
        assertTrue(out.contains("\"expires_in\":\"3599\""), out);
        assertTrue(out.contains("\"access_token\":\"***\""), out);
    }

    @Test
    void formEncodedSecretsAreMasked() {
        String out = LogSafe.body("grant_type=client_credentials&client_secret=topsecret&scope=read");
        assertFalse(out.contains("topsecret"));
        assertTrue(out.contains("grant_type=client_credentials"), out);
        assertTrue(out.contains("scope=read"), out);
    }

    @Test
    void emailsAndLongNumbersAreMasked() {
        String out = LogSafe.body("{\"payer\":\"jane.doe@example.com\",\"msisdn\":254712345678,\"amount\":1500,\"ref\":\"QGH7ABC12\"}");
        assertFalse(out.contains("jane.doe"));
        assertTrue(out.contains("j***@example.com"), out);
        assertFalse(out.contains("254712345678"));
        assertTrue(out.contains("***678"), out);
        assertTrue(out.contains("\"amount\":1500"), out);
        assertTrue(out.contains("QGH7ABC12"), out);
    }

    @Test
    void longTextIsCutShort() {
        String out = LogSafe.body("x".repeat(2000));
        assertTrue(out.length() < 700, "length " + out.length());
        assertTrue(out.contains("1400 more characters"), out);
    }

    @Test
    void nothingIsFine() {
        assertEquals("null", LogSafe.body(null));
        assertEquals("-", LogSafe.email(null));
        assertEquals("-", LogSafe.id(" "));
    }

    @Test
    void emailsAndIdsAreShortened() {
        assertEquals("j***@example.com", LogSafe.email("jane.doe@example.com"));
        assertEquals("***", LogSafe.id("abc"));
        assertEquals("8XY1...56", LogSafe.id("8XY1ABCDEF56"));
    }
}
