package com.irvinsegura.routeplanner.identity;

import java.time.Duration;

/**
 * Delivers the link to choose a new password. Identity keeps the token and never lets it reach an event or a queue
 * stored in the database; whoever implements this sends it straight away.
 */
public interface PasswordResetMailer {

    /**
     * @param link the panel's page with the token, ready to open
     * @param validity how long the link works, to tell the person
     */
    void sendResetLink(String email, String displayName, String link, Duration validity);
}
