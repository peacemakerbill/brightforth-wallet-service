package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class MailCredentialsTest {
    private static final String APP = "abcdefghijklmnop";

    @Test
    void googleAppPasswordInEveryShape() {
        String[] shapes = {
            "abcdefghijklmnop", "abcd efgh ijkl mnop", "\"abcd efgh ijkl mnop\"", "'abcd efgh ijkl mnop'",
            "\"abcdefghijklmnop\"", "'abcdefghijklmnop'", "  abcd efgh ijkl mnop  ", "\u201Cabcd efgh ijkl mnop\u201D",
            "abcd\u00A0efgh\u00A0ijkl\u00A0mnop", "\"abcd efgh ijkl mnop\"\r", "'abcd efgh ijkl mnop", "abcd efgh ijkl mnop'",
            "  \"  abcd efgh ijkl mnop  \"  ",
        };
        for (String shape : shapes) {
            assertEquals(APP, MailCredentials.password(shape, "smtp.gmail.com"), shape);
            assertEquals(APP, MailCredentials.password(shape, "mail.example.com"), shape);
            assertEquals(APP, MailCredentials.password(shape, null), shape);
        }
    }

    @Test
    void googleHostDropsSpacesInsideAnyPassword() {
        assertEquals("pass1234word", MailCredentials.password("pass 1234 word", "smtp.gmail.com"));
        assertEquals("pass1234word", MailCredentials.password("\"pass 1234 word\"", "SMTP.GMAIL.COM"));
    }

    @Test
    void otherProvidersKeepTheirSpaces() {
        assertEquals("my pass phrase 1", MailCredentials.password("my pass phrase 1", "smtp.example.com"));
        assertEquals("my pass phrase 1", MailCredentials.password("\"my pass phrase 1\"", "smtp.example.com"));
        assertEquals("p@ss'w\"ord!", MailCredentials.password("p@ss'w\"ord!", "smtp.example.com"));
    }

    @Test
    void emptyAndMissingValues() {
        assertNull(MailCredentials.password(null, "smtp.gmail.com"));
        assertEquals("", MailCredentials.password("", "smtp.gmail.com"));
        assertEquals("", MailCredentials.password("  \"\"  ", "smtp.gmail.com"));
    }

    @Test
    void plainValues() {
        assertEquals("me@example.com", MailCredentials.plain("  \"me@example.com\" "));
        assertEquals("smtp.gmail.com", MailCredentials.plain("'smtp.gmail.com'"));
        assertNull(MailCredentials.plain(null));
    }
}
