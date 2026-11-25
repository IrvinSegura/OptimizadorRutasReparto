package com.irvinsegura.routeplanner.shared.infrastructure;

import java.sql.SQLException;
import java.util.Set;

/**
 * Reads what a database failure means, so the web layer can answer without knowing about JDBC.
 */
public final class PersistenceErrors {

    // character_not_in_repertoire (a NUL in text) and untranslatable_character (bytes invalid in UTF-8)
    private static final Set<String> INVALID_TEXT_STATES = Set.of("22021", "22P05");

    private PersistenceErrors() {
    }

    /** Whether the failure is text PostgreSQL cannot store, which can only have come from the client. */
    public static boolean isInvalidText(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && INVALID_TEXT_STATES.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }
}
