package com.irvinsegura.routeplanner.shared.domain;

import java.math.BigDecimal;

/**
 * Bounds for decimals that arrive from outside (JSON, CSV, spreadsheets). A number like {@code 1e999999999} is short to
 * write but rounding it builds a value with a billion digits, which ties up a CPU for hours; anything outside these
 * bounds is refused before it is rounded or printed.
 */
public final class Decimals {

    /** Digits before the point: far beyond any real amount, quantity, weight or volume. */
    public static final int MAX_INTEGER_DIGITS = 12;
    /** Digits after the point. */
    public static final int MAX_FRACTION_DIGITS = 6;

    private Decimals() {
    }

    /**
     * Whether a decimal is safe to round and print: at most {@link #MAX_INTEGER_DIGITS} digits before the point and
     * {@link #MAX_FRACTION_DIGITS} after it, once trailing zeros are dropped. Cheap whatever the exponent.
     */
    public static boolean bounded(BigDecimal value) {
        if (value == null || value.signum() == 0) {
            return true;
        }
        // precision() and scale() only read the digits as written, so a huge exponent costs nothing here
        long integerDigits = (long) value.precision() - value.scale();
        if (integerDigits > MAX_INTEGER_DIGITS) {
            return false;
        }
        if (value.scale() <= MAX_FRACTION_DIGITS) {
            return true;
        }
        // "1.50000000" is fine: only the significant decimals count, and the scale is small enough to strip
        return value.scale() <= MAX_FRACTION_DIGITS + 64
                && value.stripTrailingZeros().scale() <= MAX_FRACTION_DIGITS;
    }
}
