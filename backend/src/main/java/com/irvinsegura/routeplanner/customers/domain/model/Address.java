package com.irvinsegura.routeplanner.customers.domain.model;

/**
 * A Mexican address: street and number, colonia, postal code, municipality and state.
 */
public record Address(String line, String neighborhood, String postalCode, String city, String state) {

    public Address {
        line = check(line, 200, "address");
        neighborhood = check(neighborhood, 120, "neighborhood");
        postalCode = check(postalCode, 10, "postal code");
        city = check(city, 120, "city");
        state = check(state, 80, "state");
        if (line == null) {
            throw new InvalidCustomerException("The address needs at least the street and number");
        }
    }

    public String formatted() {
        StringBuilder text = new StringBuilder(line);
        for (String part : new String[] {neighborhood, postalCode, city, state}) {
            if (part != null) {
                text.append(", ").append(part);
            }
        }
        return text.toString();
    }

    private static String check(String value, int maxLength, String field) {
        String clean = Customer.blankToNull(value);
        if (clean != null && clean.length() > maxLength) {
            throw new InvalidCustomerException("The %s is too long (at most %d characters)".formatted(field, maxLength));
        }
        return clean;
    }
}
