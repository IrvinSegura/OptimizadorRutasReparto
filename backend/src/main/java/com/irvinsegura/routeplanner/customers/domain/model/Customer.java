package com.irvinsegura.routeplanner.customers.domain.model;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A store or business that receives deliveries.
 *
 * @param code the customer's code in the distributor's ERP or point of sale; unique within the organization, it is
 *        how imports and integrations find the customer again
 * @param language what the customer reads notices in: {@code es} or {@code en}
 */
public record Customer(UUID id, String code, String name, String contactName, String phone, String email,
        String language, Instant createdAt) {

    public static final java.util.List<String> LANGUAGES = java.util.List.of("es", "en");

    public static final int MAX_NAME_LENGTH = 120;
    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,39}");
    private static final Pattern PHONE = Pattern.compile("\\+?[0-9][0-9 ()-]{6,24}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    public Customer {
        code = code == null ? "" : code.strip();
        name = name == null ? "" : name.strip();
        contactName = blankToNull(contactName);
        phone = blankToNull(phone);
        email = blankToNull(email);
        language = language == null || language.isBlank() ? LANGUAGES.getFirst() : language.strip();
        if (!LANGUAGES.contains(language)) {
            throw new InvalidCustomerException("The language must be one of " + LANGUAGES);
        }
        if (!CODE.matcher(code).matches()) {
            throw new InvalidCustomerException(
                    "The code must be 1 to 40 letters, digits, dots, dashes or slashes and start with a letter or digit");
        }
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            throw new InvalidCustomerException("The name must have 1 to %d characters".formatted(MAX_NAME_LENGTH));
        }
        if (contactName != null && contactName.length() > MAX_NAME_LENGTH) {
            throw new InvalidCustomerException("The contact name is too long");
        }
        if (phone != null && !PHONE.matcher(phone).matches()) {
            throw new InvalidCustomerException("Not a valid phone number: " + phone);
        }
        if (email != null && (email.length() > 254 || !EMAIL.matcher(email).matches())) {
            throw new InvalidCustomerException("Not a valid email address: " + email);
        }
    }

    /** A customer who reads Spanish. */
    public Customer(UUID id, String code, String name, String contactName, String phone, String email,
            Instant createdAt) {
        this(id, code, name, contactName, phone, email, null, createdAt);
    }

    public Customer withDetails(String name, String contactName, String phone, String email) {
        return new Customer(id, code, name, contactName, phone, email, language, createdAt);
    }

    /** A null language keeps the current one. */
    public Customer withDetails(String name, String contactName, String phone, String email, String language) {
        return new Customer(id, code, name, contactName, phone, email, language == null ? this.language : language,
                createdAt);
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
