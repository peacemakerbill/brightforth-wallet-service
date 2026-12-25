package com.brightforth.wallet.utils;

import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Decides where the pictures in an email are linked from.
 *
 * <p>The service serves its own pictures at {@code /email-assets/}, so an email can point at them instead of carrying them,
 * which keeps Gmail from showing an attachment chip under the subject. A mail reader fetches the pictures from the
 * internet, so this only works when the service has an address the internet can reach. A local or private address does not,
 * and then the pictures travel inside the email as before.
 */
public final class EmailPictureLinks {

    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");

    private EmailPictureLinks() {
    }

    /**
     * The address to link from, without a trailing slash, or null when the pictures should travel inside the email.
     * That is the case for an empty setting, the word {@code embed}, and any address a mail reader cannot reach.
     */
    public static String base(String setting) {
        if (setting == null) {
            return null;
        }
        String text = setting.strip();
        if (text.isEmpty() || text.equalsIgnoreCase("embed")) {
            return null;
        }
        URI uri;
        try {
            uri = URI.create(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if ((!scheme.equals("http") && !scheme.equals("https")) || uri.getHost() == null || uri.getQuery() != null || uri.getFragment() != null) {
            return null;
        }
        if (!reachable(uri.getHost())) {
            return null;
        }
        return text.replaceAll("/+$", "");
    }

    /** True for a host name or address that is on the public internet, false for this machine, a home or office network, or a bare container name. */
    static boolean reachable(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) {
            h = h.substring(1, h.length() - 1);
        }
        if (h.equals("localhost") || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".internal") || h.endsWith(".lan")
                || h.endsWith(".home.arpa")) {
            return false;
        }
        if (h.contains(":")) {
            return !(h.equals("::1") || h.equals("::") || h.startsWith("fe80") || h.startsWith("fc") || h.startsWith("fd"));
        }
        if (!h.contains(".")) {
            return false;
        }
        if (IPV4.matcher(h).matches()) {
            String[] part = h.split("\\.");
            int a = Integer.parseInt(part[0]);
            int b = Integer.parseInt(part[1]);
            return !(a == 0 || a == 10 || a == 127 || (a == 169 && b == 254) || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168)
                    || (a == 100 && b >= 64 && b <= 127));
        }
        return true;
    }

    /**
     * The link for one picture. The short fingerprint of its bytes goes in the address, so a changed picture has a new
     * address and a mail reader that kept the old one never shows it by mistake.
     */
    public static String url(String base, String file, byte[] bytes) {
        return base + "/email-assets/" + file + "?v=" + fingerprint(bytes);
    }

    static String fingerprint(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes), 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
