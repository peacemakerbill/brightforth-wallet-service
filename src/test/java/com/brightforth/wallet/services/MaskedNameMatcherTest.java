package com.brightforth.wallet.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class MaskedNameMatcherTest {

    @Test
    void fullFirstNameAndHiddenInitialsFit() {
        assertTrue(MaskedNameMatcher.fits("John Mwangi Kamau", "John", "M******", "K****"));
    }

    @Test
    void aWrongInitialDoesNotFit() {
        assertFalse(MaskedNameMatcher.fits("John Otieno Kamau", "John", "M******", "K****"));
    }

    @Test
    void aNameWithNoFullWordFromSafaricomNeverFits() {
        assertFalse(MaskedNameMatcher.fits("John", "J***", "M******", "K****"));
    }

    @Test
    void emptyInputNeverFits() {
        assertFalse(MaskedNameMatcher.fits("  ", "John", null, null));
        assertFalse(MaskedNameMatcher.fits(null, "John", null, null));
    }

    @Test
    void anInitialCanBeUsedOnlyOnce() {
        assertFalse(MaskedNameMatcher.fits("John Mary Mark", "John", "M******", "K****"));
    }

    @Test
    void namesSafaricomDoesNotHoldAreAllowed() {
        assertTrue(MaskedNameMatcher.fits("Bill Graham Peacemaker", "Bill", "", "P******"));
        assertTrue(MaskedNameMatcher.fits("Bill Graham Peacemaker", "Bill", null, "Peacemaker"));
    }

    @Test
    void aMissingSurnameStillDoesNotFit() {
        assertFalse(MaskedNameMatcher.fits("Bill Graham", "Bill", "", "P******"));
    }

    @Test
    void thePercentageCountsAHiddenInitialAsHalf() {
        assertEquals(75, MaskedNameMatcher.percent("Bill Graham Peacemaker", "Bill", "", "P******"));
        assertEquals(100, MaskedNameMatcher.percent("Bill Graham Peacemaker", "Bill", null, "Peacemaker"));
        assertEquals(50, MaskedNameMatcher.percent("Bill Graham", "Bill", "", "P******"));
        assertEquals(0, MaskedNameMatcher.percent("Jane Doe", "Bill", "", "P******"));
    }
}
