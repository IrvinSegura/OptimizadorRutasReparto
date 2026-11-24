package com.irvinsegura.routeplanner.organizations.domain.port;

import com.irvinsegura.routeplanner.organizations.Member;
import com.irvinsegura.routeplanner.organizations.Membership;
import com.irvinsegura.routeplanner.organizations.OrganizationMembership;
import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MemberRepository {

    void add(UUID organizationId, UUID userId, OrganizationRole role, Instant now);

    Optional<Membership> findOldestOf(UUID userId);

    Optional<Membership> find(UUID userId, UUID organizationId);

    List<Member> list(UUID organizationId);

    List<OrganizationMembership> membershipsOf(UUID userId);

    void changeRole(UUID organizationId, UUID userId, OrganizationRole role);

    void remove(UUID organizationId, UUID userId);
}
