package com.irvinsegura.routeplanner.organizations;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * What other modules may ask about organizations and their members.
 */
public interface Organizations {

    /**
     * Creates an organization with default settings and the given user as its owner. Joins the caller's transaction.
     *
     * @param timeZone an IANA time zone such as {@code America/Mexico_City}
     */
    Membership createWithOwner(String organizationName, String timeZone, UUID ownerUserId);

    /**
     * The organization a user signs in to: their oldest membership.
     */
    Optional<Membership> defaultMembershipOf(UUID userId);

    /**
     * The user's current membership in an organization, e.g. to check it still exists when a session is refreshed.
     */
    Optional<Membership> membershipOf(UUID userId, UUID organizationId);

    /**
     * Every organization the user belongs to.
     */
    List<OrganizationMembership> membershipsOf(UUID userId);

    /**
     * Members of an organization, in the order they joined.
     */
    List<Member> members(UUID organizationId);

    /**
     * Adds a user to an organization; a user who already belongs keeps their current role.
     *
     * @return the user's membership after the call
     */
    Membership addMember(UUID organizationId, UUID userId, OrganizationRole role);

    /**
     * @throws com.irvinsegura.routeplanner.organizations.domain.model.OwnerIsPermanentException for the owner's
     *         role, or to make someone owner
     */
    void changeRole(UUID organizationId, UUID userId, OrganizationRole role);

    /**
     * @throws com.irvinsegura.routeplanner.organizations.domain.model.OwnerIsPermanentException for the owner
     */
    void removeMember(UUID organizationId, UUID userId);

    String nameOf(UUID organizationId);

    /**
     * The phone customers and drivers call to reach the organization; empty until someone sets it.
     */
    Optional<String> contactPhoneOf(UUID organizationId);

    /**
     * The color and logo customers see on their tracking page.
     */
    Brand brandOf(UUID organizationId);

    /**
     * Time zone, capacity dimensions, costs and rules. The organization must be bound: its settings are only visible
     * inside its own scope.
     */
    OperatingSettings operatingSettings(UUID organizationId);

    /**
     * Every organization, for jobs that visit each one in turn with its scope bound.
     */
    List<UUID> allIds();
}
