package com.irvinsegura.routeplanner.dispatch.domain.model;

/** How the dispatch types keep free text: trimmed, cut to the column's length, null when blank. */
final class Texts {

    private Texts() {
    }

    static String limited(String text, int max) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String clean = text.strip();
        return clean.length() > max ? clean.substring(0, max) : clean;
    }
}
