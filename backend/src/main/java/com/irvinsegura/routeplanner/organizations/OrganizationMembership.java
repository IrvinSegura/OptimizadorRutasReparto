package com.irvinsegura.routeplanner.organizations;

import java.util.UUID;

/**
 * An organization a user belongs to, with its name, e.g. for choosing which one to work in.
 */
public record OrganizationMembership(UUID organizationId, String organizationName, OrganizationRole role) {
}
