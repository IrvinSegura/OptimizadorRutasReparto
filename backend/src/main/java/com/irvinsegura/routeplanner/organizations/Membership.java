package com.irvinsegura.routeplanner.organizations;

import java.util.UUID;

public record Membership(UUID organizationId, OrganizationRole role) {
}
