package com.irvinsegura.routeplanner.organizations;

/**
 * What a member may do in an organization. Drivers are not members: they use the driver app with a device session.
 */
public enum OrganizationRole {
    // Everything, including the plan and the roles of administrators; the one who created the organization
    OWNER,
    // Users, fleet, customers, settings and integrations
    ADMIN,
    // Orders, planning, publishing and following the day's routes
    DISPATCHER,
    // Reads plans, live tracking and reports
    VIEWER
}
