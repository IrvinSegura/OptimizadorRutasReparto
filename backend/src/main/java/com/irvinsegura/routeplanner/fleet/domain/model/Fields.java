package com.irvinsegura.routeplanner.fleet.domain.model;

/** Field checks the model types of this package share. */
final class Fields {

    private Fields() {
    }

    static String required(String value, int maxLength, String field) {
        String clean = optional(value, maxLength, field);
        if (clean == null) {
            throw new InvalidFleetException("The %s is required".formatted(field));
        }
        return clean;
    }

    static String optional(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String clean = value.strip();
        if (clean.length() > maxLength) {
            throw new InvalidFleetException("The %s is too long (at most %d characters)".formatted(field, maxLength));
        }
        return clean;
    }

    static void checkCost(Long cents, String field) {
        if (cents != null && (cents < 0 || cents > 100_000_000)) {
            throw new InvalidFleetException("The %s must be between 0 and 1,000,000.00".formatted(field));
        }
    }
}
