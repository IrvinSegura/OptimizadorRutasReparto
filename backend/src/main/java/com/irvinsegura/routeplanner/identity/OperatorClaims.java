package com.irvinsegura.routeplanner.identity;

/**
 * Claims of an operator's access token, besides the standard ones ({@code sub} is the user id).
 */
public final class OperatorClaims {

    /**
     * The organization the token was issued for; every request made with it runs in that organization.
     */
    public static final String ORGANIZATION = "oid";

    /**
     * The operator's role in that organization, as a single-element list.
     */
    public static final String ROLES = "roles";

    private OperatorClaims() {
    }
}
