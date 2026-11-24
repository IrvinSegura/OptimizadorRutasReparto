package com.irvinsegura.routeplanner.organizations;

import java.time.Instant;
import java.util.UUID;

public record Member(UUID userId, OrganizationRole role, Instant joinedAt) {
}
