package com.brightforth.wallet.config;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Every M-Pesa setting, and the addresses Safaricom calls back. None of the callback paths contain the word "mpesa",
 * because Safaricom's sandbox rejects any registered address that does ("400.002.02 Invalid CallBackURL").
 */
@Component
public class Mpesa {
    public final String baseUrl;
    public final String consumerKey;
    public final String consumerSecret;
    /** The shortcode customers are asked to pay with an STK push. */
    public final String shortcode;
    public final String passkey;
    public final String callbackUrl;
    public final String callbackSecret;
    /** The paybill customers pay by hand. Falls back to the STK shortcode. */
    public final String paybill;
    private final String publicUrl;
    public final String initiatorName;
    public final String initiatorPassword;
    /** A path to Safaricom's X.509 certificate, or the certificate text itself. */
    public final String certificate;
    public final boolean b2cEnabled;
    public final long b2cMinShillings;
    public final long b2cMaxShillings;
    public final String c2bResponseType;
    public final String pullNominatedNumber;
    public final boolean nameCheck;
    public final int nameChecksPerHour;
    public final String nameCheckShortcode;
    public final List<String> allowedIps;
    public final boolean trustProxy;

    public Mpesa(@Value("${mpesa.base-url}") String baseUrl,
                 @Value("${mpesa.consumer-key}") String consumerKey,
                 @Value("${mpesa.consumer-secret}") String consumerSecret,
                 @Value("${mpesa.shortcode}") String shortcode,
                 @Value("${mpesa.passkey}") String passkey,
                 @Value("${mpesa.callback-url}") String callbackUrl,
                 @Value("${mpesa.callback-secret}") String callbackSecret,
                 @Value("${mpesa.paybill}") String paybill,
                 @Value("${mpesa.public-url}") String publicUrl,
                 @Value("${mpesa.initiator-name}") String initiatorName,
                 @Value("${mpesa.initiator-password}") String initiatorPassword,
                 @Value("${mpesa.certificate}") String certificate,
                 @Value("${mpesa.b2c.enabled}") boolean b2cEnabled,
                 @Value("${mpesa.b2c.min-shillings}") long b2cMinShillings,
                 @Value("${mpesa.b2c.max-shillings}") long b2cMaxShillings,
                 @Value("${mpesa.c2b.response-type}") String c2bResponseType,
                 @Value("${mpesa.pull.nominated-number}") String pullNominatedNumber,
                 @Value("${mpesa.name-check.enabled}") boolean nameCheck,
                 @Value("${mpesa.name-check.per-hour}") int nameChecksPerHour,
                 @Value("${mpesa.name-check.shortcode}") String nameCheckShortcode,
                 @Value("${mpesa.callback-allowed-ips}") List<String> allowedIps,
                 @Value("${mpesa.trust-proxy}") boolean trustProxy) {
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.consumerKey = consumerKey;
        this.consumerSecret = consumerSecret;
        this.shortcode = shortcode.trim();
        this.passkey = passkey;
        this.callbackUrl = callbackUrl.trim();
        this.callbackSecret = callbackSecret;
        this.paybill = paybill.isBlank() ? shortcode.trim() : paybill.trim();
        this.publicUrl = publicUrl.trim().replaceAll("/+$", "");
        this.initiatorName = initiatorName;
        this.initiatorPassword = initiatorPassword;
        this.certificate = certificate;
        this.b2cEnabled = b2cEnabled;
        this.b2cMinShillings = b2cMinShillings;
        this.b2cMaxShillings = b2cMaxShillings;
        this.c2bResponseType = c2bResponseType;
        this.pullNominatedNumber = pullNominatedNumber;
        this.nameCheck = nameCheck;
        this.nameChecksPerHour = nameChecksPerHour;
        this.nameCheckShortcode = nameCheckShortcode.isBlank() ? this.paybill : nameCheckShortcode.trim();
        this.allowedIps = allowedIps.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        this.trustProxy = trustProxy;
    }

    public boolean production() {
        return baseUrl.contains("api.safaricom.co.ke");
    }

    public boolean stkConfigured() {
        return !consumerKey.isBlank() && !consumerSecret.isBlank() && !passkey.isBlank() && (!callbackUrl.isBlank() || callbacksReady());
    }

    public boolean apiConfigured() {
        return !consumerKey.isBlank() && !consumerSecret.isBlank();
    }

    /** Needed by every request that is answered later: payouts, balance, status and reversal. */
    public boolean initiatorConfigured() {
        return apiConfigured() && !initiatorName.isBlank() && !initiatorPassword.isBlank() && !certificate.isBlank() && callbacksReady();
    }

    public boolean callbacksReady() {
        return callbackSecret.length() >= 16 && !publicBase().isEmpty();
    }

    /** The public address of this service. Taken from MPESA_PUBLIC_URL, or from the host of MPESA_CALLBACK_URL. */
    public String publicBase() {
        if (!publicUrl.isEmpty()) return publicUrl;
        if (callbackUrl.isEmpty()) return "";
        try {
            URI u = URI.create(callbackUrl);
            if (u.getScheme() == null || u.getRawAuthority() == null) return "";
            return u.getScheme() + "://" + u.getRawAuthority();
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private String hook(String path) {
        return publicBase() + "/webhooks/" + path.replace("{secret}", callbackSecret);
    }

    public String stkUrl() {
        return callbackUrl.isEmpty() ? hook("stk/{secret}") : callbackUrl;
    }

    public String c2bValidationUrl() {
        return hook("c2b/{secret}/validation");
    }

    public String c2bConfirmationUrl() {
        return hook("c2b/{secret}/confirmation");
    }

    public String b2cResultUrl() {
        return hook("b2c/{secret}/result");
    }

    public String b2cTimeoutUrl() {
        return hook("b2c/{secret}/timeout");
    }

    public String opsResultUrl() {
        return hook("ops/{secret}/result");
    }

    public String opsTimeoutUrl() {
        return hook("ops/{secret}/timeout");
    }

    public String pullUrl() {
        return hook("pull/{secret}");
    }

    /** True when {@code given} is the secret from the callback address. Compares in constant time. */
    public boolean secretMatches(String given) {
        byte[] want = callbackSecret.getBytes(StandardCharsets.UTF_8);
        return want.length >= 16 && given != null && MessageDigest.isEqual(want, given.getBytes(StandardCharsets.UTF_8));
    }

    /** True when no allowlist is set, or the caller is on it. */
    public boolean ipAllowed(String remote, String forwardedFor) {
        if (allowedIps.isEmpty()) return true;
        String ip = remote;
        if (trustProxy && forwardedFor != null && !forwardedFor.isBlank()) ip = forwardedFor.split(",")[0].trim();
        return ip != null && allowedIps.contains(ip);
    }
}
