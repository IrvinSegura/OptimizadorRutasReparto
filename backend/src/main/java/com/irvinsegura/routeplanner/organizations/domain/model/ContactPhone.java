package com.irvinsegura.routeplanner.organizations.domain.model;

import java.util.regex.Pattern;

/**
 * The phone customers and drivers call to reach the organization, as people write it: digits with optional spaces,
 * dashes, parentheses and a leading plus.
 */
public final class ContactPhone {

    private static final Pattern VALID = Pattern.compile("\\+?[0-9][0-9 ()-]{6,24}");

    private ContactPhone() {
    }

    /**
     * @return the phone without surrounding blanks, or null for an empty one
     * @throws InvalidSettingsException when it does not look like a phone number
     */
    public static String normalize(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String stripped = phone.strip().replaceAll("\\s+", " ");
        if (!VALID.matcher(stripped).matches() || stripped.chars().filter(Character::isDigit).count() < 7) {
            throw new InvalidSettingsException("The contact phone needs 7 to 15 digits, e.g. 81 1234 5678");
        }
        return stripped;
    }
}
