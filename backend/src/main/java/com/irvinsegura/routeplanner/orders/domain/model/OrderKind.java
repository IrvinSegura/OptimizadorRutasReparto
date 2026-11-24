package com.irvinsegura.routeplanner.orders.domain.model;

import java.text.Normalizer;
import java.util.Locale;

public enum OrderKind {
    DELIVERY("ENTREGA"),
    PICKUP("RECOLECCION"),
    /** Delivers full crates and collects the empty returnable ones. */
    DELIVERY_AND_RETURN("ENTREGA_Y_RETORNO");

    private final String spanishName;

    OrderKind(String spanishName) {
        this.spanishName = spanishName;
    }

    /**
     * Parses the English or Spanish name; blank is a delivery.
     */
    public static OrderKind parse(String text) {
        if (text == null || text.isBlank()) {
            return DELIVERY;
        }
        String normalized = normalize(text);
        for (OrderKind kind : values()) {
            if (kind.name().equals(normalized) || kind.spanishName.equals(normalized)) {
                return kind;
            }
        }
        throw new InvalidOrderException(
                "Unknown kind '%s': use ENTREGA, RECOLECCION or ENTREGA_Y_RETORNO".formatted(text));
    }

    static String normalize(String text) {
        return Normalizer.normalize(text.strip(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[\\s-]+", "_")
                .toUpperCase(Locale.ROOT);
    }
}
