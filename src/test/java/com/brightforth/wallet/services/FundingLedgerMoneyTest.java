package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class FundingLedgerMoneyTest {

    @Test
    void centsBecomeDollars() {
        assertEquals(new BigDecimal("12.34"), FundingLedger.usd(1234));
        assertEquals(new BigDecimal("0.05"), FundingLedger.usd(5));
        assertEquals(new BigDecimal("100.00"), FundingLedger.usd(10_000));
    }

    @Test
    void theScaleIsAlwaysTwoPlaces() {
        assertEquals(2, FundingLedger.usd(7).scale());
        assertEquals(2, FundingLedger.usd(7_000_000).scale());
    }
}
