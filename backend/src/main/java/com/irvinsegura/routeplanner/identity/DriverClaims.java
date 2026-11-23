package com.irvinsegura.routeplanner.identity;

/**
 * Claims of a driver's access token. {@code sub} is the driver id, {@link OperatorClaims#ORGANIZATION} the
 * organization and {@link OperatorClaims#ROLES} holds {@value #ROLE}.
 */
public final class DriverClaims {

    public static final String ROLE = "DRIVER";

    /**
     * The phone the driver signed in on; revoking it ends the session at once.
     */
    public static final String DEVICE = "did";

    private DriverClaims() {
    }
}
