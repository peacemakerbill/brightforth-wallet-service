package com.brightforth.wallet.utils;

/** Kenyan M-Pesa phone numbers. */
public final class PhoneNumbers {
    private PhoneNumbers() {}

    /**
     * Turns a Kenyan mobile number into the 254XXXXXXXXX form M-Pesa uses. Accepts 2547XXXXXXXX, +2547XXXXXXXX,
     * 07XXXXXXXX, 01XXXXXXXX, 7XXXXXXXX and 1XXXXXXXX, with spaces or dashes.
     *
     * @return the 12 digit number, or null when the input is not a Kenyan mobile number
     */
    public static String normalize(String raw) {
        if (raw == null) return null;
        String digits = raw.replaceAll("[^0-9]", "");
        String full = null;
        if (digits.length() == 12 && digits.startsWith("254")) full = digits;
        else if (digits.length() == 10 && digits.startsWith("0")) full = "254" + digits.substring(1);
        else if (digits.length() == 9) full = "254" + digits;
        if (full == null) return null;
        char first = full.charAt(3);
        return first == '7' || first == '1' ? full : null;
    }

    /** 254712345678 becomes 254712****78. */
    public static String mask(String msisdn) {
        if (msisdn == null || msisdn.length() < 8) return "****";
        return msisdn.substring(0, 6) + "****" + msisdn.substring(msisdn.length() - 2);
    }
}
