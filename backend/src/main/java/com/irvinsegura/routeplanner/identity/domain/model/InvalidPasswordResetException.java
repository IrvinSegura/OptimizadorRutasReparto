package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

/**
 * Unknown, used and expired links all look the same, so a guessed token learns nothing.
 */
public class InvalidPasswordResetException extends NotFoundException {

    public InvalidPasswordResetException() {
        super("INVALID_RESET_LINK", "This link is not valid anymore; ask for a new one");
    }
}
