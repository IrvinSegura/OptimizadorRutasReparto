package com.irvinsegura.routeplanner.orders.domain.model;

/**
 * How badly an order must go out today: the optimizer leaves NORMAL orders out first when not everything fits.
 */
public enum OrderPriority {
    NORMAL("NORMAL"),
    HIGH("ALTA"),
    /** Left out only if it is impossible to deliver. */
    MUST_DELIVER("OBLIGATORIA");

    private final String spanishName;

    OrderPriority(String spanishName) {
        this.spanishName = spanishName;
    }

    /**
     * Parses the English or Spanish name; blank is normal.
     */
    public static OrderPriority parse(String text) {
        if (text == null || text.isBlank()) {
            return NORMAL;
        }
        String normalized = OrderKind.normalize(text);
        for (OrderPriority priority : values()) {
            if (priority.name().equals(normalized) || priority.spanishName.equals(normalized)) {
                return priority;
            }
        }
        throw new InvalidOrderException("Unknown priority '%s': use NORMAL, ALTA or OBLIGATORIA".formatted(text));
    }
}
