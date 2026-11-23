package com.irvinsegura.routeplanner.notifications.domain.model;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Turns the contact data customers were captured with into addresses a provider accepts.
 */
public final class Recipients {

    /** Mexico: a bare ten-digit number is a Mexican one. */
    public static final String DEFAULT_COUNTRY_CODE = "52";

    private static final Pattern EMAIL = Pattern.compile("[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}");
    private static final int MAX_EMAIL = 254;

    private Recipients() {
    }

    /**
     * The number in international format without the plus sign, as the WhatsApp Cloud API takes it. Spaces, dashes,
     * dots and parentheses are ignored; "+" or "00" start an international number, ten digits are a Mexican one.
     *
     * @return empty when it cannot be a phone number
     */
    public static Optional<String> whatsappNumber(String phone) {
        if (phone == null || phone.isBlank()) {
            return Optional.empty();
        }
        String trimmed = phone.strip();
        boolean international = trimmed.startsWith("+") || trimmed.startsWith("00");
        String digits = trimmed.replaceAll("[\\s().+-]", "");
        if (!digits.matches("\\d+")) {
            return Optional.empty();
        }
        if (international && digits.startsWith("00")) {
            digits = digits.substring(2);
        }
        if (!international && digits.length() == 10) {
            digits = DEFAULT_COUNTRY_CODE + digits;
        }
        return digits.length() >= 11 && digits.length() <= 15 ? Optional.of(digits) : Optional.empty();
    }

    public static Optional<String> email(String email) {
        if (email == null || email.isBlank()) {
            return Optional.empty();
        }
        String trimmed = email.strip();
        return trimmed.length() <= MAX_EMAIL && EMAIL.matcher(trimmed).matches() ? Optional.of(trimmed)
                : Optional.empty();
    }

    /**
     * What the panel shows of a recipient: enough to recognize it, not to harvest it.
     */
    public static String masked(NoticeChannel channel, String recipient) {
        if (channel == NoticeChannel.EMAIL) {
            int at = recipient.indexOf('@');
            return at <= 1 ? "***" + recipient.substring(Math.max(at, 0))
                    : recipient.charAt(0) + "***" + recipient.substring(at);
        }
        return recipient.length() <= 4 ? "****"
                : "+" + "*".repeat(recipient.length() - 4) + recipient.substring(recipient.length() - 4);
    }
}
