package com.irvinsegura.routeplanner.shared.web;

/**
 * Who may call an endpoint, as {@code @PreAuthorize} expressions. Roles are the organization roles in the access
 * token; drivers never hold one of these, and neither do API keys, which only reach the endpoints that name one of
 * their scopes.
 */
public final class AccessRules {

    /** Owners and admins: catalogs that change rarely (fleet, settings). */
    public static final String ADMINISTER = "hasAnyRole('OWNER', 'ADMIN')";

    /** Everyone who plans and dispatches: orders, customers, scenarios. */
    public static final String PLAN = "hasAnyRole('OWNER', 'ADMIN', 'DISPATCHER')";

    /** Every member, including read-only viewers. */
    public static final String VIEW = "hasAnyRole('OWNER', 'ADMIN', 'DISPATCHER', 'VIEWER')";

    /** Members, or another system with an API key that may read orders. */
    public static final String VIEW_ORDERS = VIEW + " or hasAuthority('SCOPE_orders:read')";

    /** Whoever plans, or another system with an API key that may capture and change orders. */
    public static final String PLAN_ORDERS = PLAN + " or hasAuthority('SCOPE_orders:write')";

    /** Members, or another system with an API key that may follow the day's routes. */
    public static final String VIEW_ROUTES = VIEW + " or hasAuthority('SCOPE_routes:read')";

    private AccessRules() {
    }
}
