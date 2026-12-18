package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProviderAvailabilityServiceTest {

    private static ProviderAvailabilityService.Provider find(ProviderAvailabilityService.Availability a, String name) {
        return a.providers().stream().filter(p -> p.provider().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void listsAllFiveProvidersAndNoneIsReadyWithoutKeys() {
        ProviderAvailabilityService.Availability a = new ProviderAvailabilityService(new MockEnvironment()).current();
        assertEquals(5, a.providers().size());
        for (ProviderAvailabilityService.Provider p : a.providers()) {
            assertFalse(p.deposit(), p.provider());
            assertFalse(p.withdraw(), p.provider());
        }
        assertTrue(a.depositsOpen());
        assertTrue(a.withdrawalsOpen());
    }

    @Test
    void aProviderIsReadyOnlyWhenEverythingItNeedsIsSet() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("nowpayments.api-key", "key")
                .withProperty("stripe.secret-key", "sk")
                .withProperty("stripe.publishable-key", "pk");
        ProviderAvailabilityService.Availability a = new ProviderAvailabilityService(env).current();
        assertTrue(find(a, "NOWPAYMENTS").deposit());
        assertFalse(find(a, "NOWPAYMENTS").withdraw());
        assertTrue(find(a, "STRIPE").deposit());
        assertTrue(find(a, "STRIPE").withdraw());
        assertFalse(find(a, "PAYPAL").deposit());
    }

    @Test
    void payoutsNeedTheDashboardLoginForNowPayments() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("nowpayments.api-key", "key")
                .withProperty("nowpayments.payout-email", "ops@example.com")
                .withProperty("nowpayments.payout-password", "pw");
        assertTrue(find(new ProviderAvailabilityService(env).current(), "NOWPAYMENTS").withdraw());
    }

    @Test
    void featureSwitchesAreReported() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("feature.wallet-deposits", "false")
                .withProperty("feature.wallet-payouts", "off");
        ProviderAvailabilityService.Availability a = new ProviderAvailabilityService(env).current();
        assertFalse(a.depositsOpen());
        assertFalse(a.withdrawalsOpen());
    }
}
