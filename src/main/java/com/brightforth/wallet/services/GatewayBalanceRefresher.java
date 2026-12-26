package com.brightforth.wallet.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Asks every payment gateway for the platform's own balance on a timer and saves each answer, so finance opens the screen
 * to a recent number instead of having to ask. Stripe, PayPal, Flutterwave and NOWPayments answer straight away. M-Pesa
 * answers later by callback, and that real balance is saved when it arrives.
 *
 * Every answer is saved the same way a manual check is saved, with "system" as the one who asked. A gateway that is not
 * set up simply saves an error line, which is also worth seeing. One gateway failing never stops the others.
 *
 * Set wallet.gateway-balances.refresh-enabled to false to turn it off, and wallet.gateway-balances.refresh-ms to change
 * how often it runs (one hour by default).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GatewayBalanceRefresher {

    private final ProviderBalanceService providerBalanceService;

    @Value("${wallet.gateway-balances.refresh-enabled:true}")
    private boolean enabled;

    @Scheduled(initialDelayString = "${wallet.gateway-balances.initial-delay-ms:300000}",
            fixedDelayString = "${wallet.gateway-balances.refresh-ms:3600000}")
    public void refresh() {
        if (!enabled) {
            return;
        }
        List<Runnable> asks = List.of(
                () -> providerBalanceService.getStripeBalance("system"),
                () -> providerBalanceService.getPaypalBalance("system"),
                () -> providerBalanceService.getFlutterwaveBalance("system"),
                () -> providerBalanceService.getNowPaymentsBalance("system"),
                () -> providerBalanceService.getMpesaBalance("system"));
        for (Runnable ask : asks) {
            try {
                ask.run();
            } catch (RuntimeException e) {
                log.warn("Scheduled gateway balance check failed: {}", e.getMessage());
            }
        }
    }
}
