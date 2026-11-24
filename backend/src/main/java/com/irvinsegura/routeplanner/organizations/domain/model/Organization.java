package com.irvinsegura.routeplanner.organizations.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A distributor using the platform: the tenant every piece of business data belongs to.
 */
public record Organization(UUID id, String name, Instant createdAt) {

    public static final int MAX_NAME_LENGTH = 80;

    public Organization {
        Objects.requireNonNull(id);
        Objects.requireNonNull(createdAt);
    }

    public static Organization create(UUID id, String name, Instant now) {
        return new Organization(id, checkedName(name), now);
    }

    public Organization renamed(String name) {
        return new Organization(id, checkedName(name), createdAt);
    }

    private static String checkedName(String name) {
        String stripped = name == null ? "" : name.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_NAME_LENGTH) {
            throw new InvalidOrganizationException(
                    "The name must have between 1 and %d characters".formatted(MAX_NAME_LENGTH));
        }
        return stripped;
    }
}
