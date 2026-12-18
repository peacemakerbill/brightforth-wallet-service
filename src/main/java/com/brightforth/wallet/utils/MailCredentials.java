package com.brightforth.wallet.utils;

import java.util.Locale;

/**
 * Cleans mail settings the way people paste them. A Google app password is shown as four groups of four letters, and
 * ends up in .env files with quotes, without quotes, with the spaces or without them. All of these mean the same thing
 * to Google, so all of them are accepted here:
 *
 * <pre>
 * MAIL_PASSWORD=abcdefghijklmnop
 * MAIL_PASSWORD=abcd efgh ijkl mnop
 * MAIL_PASSWORD="abcd efgh ijkl mnop"
 * MAIL_PASSWORD='abcdefghijklmnop'
 * </pre>
 *
 * Quotes around the whole value are removed. Spaces inside the value are removed only when they cannot be part of the
 * password: the host is Google, or the value is exactly sixteen letters once the spaces are gone. Any other SMTP
 * provider keeps its password as typed, spaces included.
 */
public final class MailCredentials {
    private static final String QUOTES = "\"'`\u201C\u201D\u2018\u2019\u00AB\u00BB";
    private static final String BLANKS = "[\\s\\u00A0\\u2007\\u200B\\u202F\\uFEFF]+";

    private MailCredentials() {
    }

    /** A user name, host or address: outer blanks and quotes removed, null stays null. */
    public static String plain(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.replaceAll("^" + BLANKS + "|" + BLANKS + "$", "");
        while (value.length() >= 2 && QUOTES.indexOf(value.charAt(0)) >= 0 && QUOTES.indexOf(value.charAt(value.length() - 1)) >= 0) {
            value = value.substring(1, value.length() - 1).replaceAll("^" + BLANKS + "|" + BLANKS + "$", "");
        }
        return value;
    }

    /** The password to send to the SMTP server. {@code host} decides whether spaces inside it are dropped. */
    public static String password(String raw, String host) {
        String value = plain(raw);
        if (value == null || value.isEmpty()) {
            return value;
        }
        String compact = value.replaceAll(BLANKS, "");
        String bare = stripQuotes(compact);
        if (bare.matches("[A-Za-z]{16}")) {
            return bare;
        }
        if (isGoogle(host)) {
            return compact;
        }
        return value;
    }

    private static boolean isGoogle(String host) {
        String h = plain(host);
        if (h == null) {
            return false;
        }
        h = h.toLowerCase(Locale.ROOT);
        return h.endsWith("gmail.com") || h.endsWith("google.com") || h.endsWith("googlemail.com");
    }

    private static String stripQuotes(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            if (QUOTES.indexOf(c) < 0) {
                out.append(c);
            }
        }
        return out.toString();
    }
}
