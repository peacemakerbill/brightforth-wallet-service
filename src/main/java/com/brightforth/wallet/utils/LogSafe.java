package com.brightforth.wallet.utils;

import java.util.regex.Pattern;

/**
 * Makes text safe to put in a log. Provider replies and callbacks can carry access tokens, secrets, payer emails and phone
 * numbers, so what is logged goes through here first: secret fields and emails are masked, long numbers keep only their last
 * three digits, and long text is cut short.
 */
public final class LogSafe {
    private static final int LIMIT = 600;
    private static final Pattern SECRET_JSON = Pattern.compile(
            "(\"[^\"]*(?:token|secret|password|passkey|authorization|credential|signature|api[_-]?key|key)[^\"]*\"\\s*:\\s*)\"[^\"]*\"",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SECRET_FORM = Pattern.compile(
            "((?:token|secret|password|passkey|signature|key)[\\w-]*=)[^&\\s]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL = Pattern.compile("([\\w.+-])[\\w.+-]*@([\\w-]+(?:\\.[\\w-]+)+)");
    private static final Pattern LONG_NUMBER = Pattern.compile("(?<![\\w.])\\d{6,}(\\d{3})(?![\\w.])");

    private LogSafe() {}

    /** A reply or request body for a log line. */
    public static String body(Object text) {
        if (text == null) return "null";
        String s = String.valueOf(text).replaceAll("\\s+", " ").trim();
        s = SECRET_JSON.matcher(s).replaceAll("$1\"***\"");
        s = SECRET_FORM.matcher(s).replaceAll("$1***");
        s = EMAIL.matcher(s).replaceAll("$1***@$2");
        s = LONG_NUMBER.matcher(s).replaceAll("***$1");
        if (s.length() > LIMIT) s = s.substring(0, LIMIT) + "... (" + (s.length() - LIMIT) + " more characters)";
        return s;
    }

    /** An email address as {@code j***@example.com}. */
    public static String email(String email) {
        if (email == null || email.isBlank()) return "-";
        return EMAIL.matcher(email).replaceAll("$1***@$2");
    }

    /** An identifier from a provider, as its first four and last two characters. */
    public static String id(String id) {
        if (id == null || id.isBlank()) return "-";
        return id.length() <= 8 ? "***" : id.substring(0, 4) + "..." + id.substring(id.length() - 2);
    }
}
