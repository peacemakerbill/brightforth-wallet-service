package com.brightforth.wallet.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Which payment providers this server can really use right now. A provider counts as ready for deposits or withdrawals
 * when every setting it needs has a value, and the answer follows settings that staff change in the console.
 * The app asks for this list so that it only offers what will work, and the start up log prints it.
 */
@Slf4j
@Service
public class ProviderAvailabilityService {

    public record Provider(String provider, String label, boolean deposit, boolean withdraw) {
    }

    public record Availability(boolean depositsOpen, boolean withdrawalsOpen, List<Provider> providers) {
    }

    private final Environment environment;

    public ProviderAvailabilityService(Environment environment) {
        this.environment = environment;
    }

    public Availability current() {
        List<Provider> list = new ArrayList<>();
        list.add(new Provider("MPESA", "M-Pesa",
                set("mpesa.daraja.consumer-key", "mpesa.daraja.consumer-secret", "mpesa.daraja.shortcode", "mpesa.daraja.passkey"),
                set("mpesa.daraja.consumer-key", "mpesa.daraja.consumer-secret",
                        "mpesa.daraja.b2c.initiator-name", "mpesa.daraja.b2c.initiator-password")));
        list.add(new Provider("STRIPE", "Card (Stripe)",
                set("stripe.secret-key", "stripe.publishable-key"),
                set("stripe.secret-key")));
        list.add(new Provider("PAYPAL", "PayPal",
                set("paypal.client-id", "paypal.client-secret"),
                set("paypal.client-id", "paypal.client-secret")));
        list.add(new Provider("FLUTTERWAVE", "Flutterwave",
                set("flutterwave.client-id", "flutterwave.client-secret"),
                set("flutterwave.client-id", "flutterwave.client-secret")));
        list.add(new Provider("NOWPAYMENTS", "Crypto (NOWPayments)",
                set("nowpayments.api-key"),
                set("nowpayments.api-key", "nowpayments.payout-email", "nowpayments.payout-password")));
        return new Availability(open("feature.wallet-deposits"), open("feature.wallet-payouts"), List.copyOf(list));
    }

    @EventListener(ApplicationReadyEvent.class)
    void announce() {
        for (Provider p : current().providers()) {
            log.info("Payment provider {}: deposits {}, withdrawals {}", p.label(),
                    p.deposit() ? "ready" : "not set up", p.withdraw() ? "ready" : "not set up");
        }
    }

    private boolean set(String... keys) {
        for (String key : keys) {
            String value = environment.getProperty(key);
            if (value == null || value.isBlank()) {
                return false;
            }
        }
        return true;
    }

    /** True unless the switch was turned off, the same rule the feature filter applies. */
    private boolean open(String feature) {
        String value = environment.getProperty(feature);
        if (value == null || value.isBlank()) {
            return true;
        }
        String t = value.trim().toLowerCase(Locale.ROOT);
        return !(t.equals("false") || t.equals("off") || t.equals("no") || t.equals("0"));
    }
}
