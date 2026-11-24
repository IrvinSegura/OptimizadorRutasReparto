package com.irvinsegura.routeplanner.organizations.domain.model;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The organization's color on the customer's tracking page, as a six-digit hex such as {@code #1a56db}.
 */
public final class BrandColor {

    private static final Pattern VALID = Pattern.compile("#[0-9a-f]{6}");

    private BrandColor() {
    }

    /**
     * @return the color in lower case with its hash, or null for an empty one (the platform's blue)
     * @throws InvalidSettingsException when it is not a six-digit hex color
     */
    public static String normalize(String color) {
        if (color == null || color.isBlank()) {
            return null;
        }
        String value = color.strip().toLowerCase(Locale.ROOT);
        if (!value.startsWith("#")) {
            value = "#" + value;
        }
        if (!VALID.matcher(value).matches()) {
            throw new InvalidSettingsException("The brand color must be a hex color such as #1a56db");
        }
        return value;
    }
}
