package com.brightforth.wallet.utils;

import java.nio.ByteBuffer;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * One time codes from a shared secret, as defined in RFC 6238 (the codes an authenticator app shows).
 * NOWPayments asks for such a code before it releases a payout, so the wallet computes it instead of waiting for a person.
 */
public final class Totp {
    private static final String BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final int STEP_SECONDS = 30;

    private Totp() {
    }

    /** The six digit code for the given moment, in seconds since 1970. */
    public static String code(String base32Secret, long epochSeconds) {
        return code(base32Secret, epochSeconds, 6);
    }

    /** The code with the given number of digits (6 to 8). */
    public static String code(String base32Secret, long epochSeconds, int digits) {
        if (digits < 6 || digits > 8) {
            throw new IllegalArgumentException("A code has between 6 and 8 digits.");
        }
        byte[] key = decode(base32Secret);
        byte[] counter = ByteBuffer.allocate(8).putLong(Math.floorDiv(epochSeconds, STEP_SECONDS)).array();
        byte[] hash;
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            hash = mac.doFinal(counter);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA1 is not available", e);
        }
        int offset = hash[hash.length - 1] & 0x0f;
        int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);
        long modulus = 1;
        for (int i = 0; i < digits; i++) {
            modulus *= 10;
        }
        return String.format("%0" + digits + "d", binary % modulus);
    }

    /** Reads a base32 secret the way authenticator apps show it: upper or lower case, with spaces, dashes or padding. */
    static byte[] decode(String secret) {
        if (secret == null) {
            throw new IllegalArgumentException("The secret is empty.");
        }
        String clean = secret.toUpperCase(Locale.ROOT).replaceAll("[\\s=-]", "");
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("The secret is empty.");
        }
        byte[] out = new byte[clean.length() * 5 / 8];
        int buffer = 0;
        int bits = 0;
        int index = 0;
        for (int i = 0; i < clean.length(); i++) {
            int value = BASE32.indexOf(clean.charAt(i));
            if (value < 0) {
                throw new IllegalArgumentException("The secret is not base32.");
            }
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                out[index++] = (byte) ((buffer >> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return out;
    }
}
