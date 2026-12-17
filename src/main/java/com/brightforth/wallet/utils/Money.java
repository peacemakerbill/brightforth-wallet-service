package com.brightforth.wallet.utils;

import java.math.BigDecimal;

public final class Money {
    private Money() {}

    /** "100", "100.5" or "100.00" as KES cents. Null when it is not a positive amount with at most two decimals. */
    public static Long cents(Object shillings) {
        if (shillings == null) return null;
        try {
            BigDecimal value = new BigDecimal(String.valueOf(shillings).trim());
            if (value.signum() <= 0 || value.stripTrailingZeros().scale() > 2) return null;
            return value.movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return null;
        }
    }
}
