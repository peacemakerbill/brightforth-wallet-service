package com.brightforth.wallet.utils;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MaskedNameMatcherTest {
    @Test
    void fullNameFitsWhenFirstNameShownInFull() {
        assertTrue(MaskedNameMatcher.fits("John Mwangi Kamau", "John", "M*****", "K*****"));
    }

    @Test
    void wrongFirstNameDoesNotFit() {
        assertFalse(MaskedNameMatcher.fits("Peter Mwangi Kamau", "John", "M*****", "K*****"));
    }

    @Test
    void hiddenNamesNeedTheirInitial() {
        assertFalse(MaskedNameMatcher.fits("John Otieno", "John", "M*****", "K*****"));
    }

    @Test
    void anInitialIsUsedOnce() {
        assertFalse(MaskedNameMatcher.fits("John Mwangi Mutua", "John", "M*****", "K*****"));
    }

    @Test
    void casingAndPunctuationAreIgnored() {
        assertTrue(MaskedNameMatcher.fits("  john   m. kamau ", "JOHN", "M*****", "K*****"));
    }

    @Test
    void anAllHiddenNameNeverFits() {
        assertFalse(MaskedNameMatcher.fits("John", "J***", "M*****", "K*****"));
    }
}
