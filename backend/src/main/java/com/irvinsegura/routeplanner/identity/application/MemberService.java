package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.identity.domain.model.MemberPolicy;
import com.irvinsegura.routeplanner.identity.domain.model.User;
import com.irvinsegura.routeplanner.identity.domain.port.UserRepository;
import com.irvinsegura.routeplanner.organizations.Member;
import com.irvinsegura.routeplanner.organizations.OrganizationMembership;
import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.organizations.MemberNotFoundException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The team of an organization. A removed member's refresh token stops working at once (refresh checks the membership);
 * an access token already issued lasts until it expires, at most 15 minutes.
 */
@Service
public class MemberService {

    private final Organizations organizations;
    private final UserRepository users;

    MemberService(Organizations organizations, UserRepository users) {
        this.organizations = organizations;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<MemberView> members(UUID organizationId) {
        List<Member> members = organizations.members(organizationId);
        Map<UUID, User> byId = users.findAllById(members.stream().map(Member::userId).toList()).stream()
                .collect(Collectors.toMap(User::id, Function.identity()));
        return members.stream()
                .filter(member -> byId.containsKey(member.userId()))
                .map(member -> {
                    User user = byId.get(member.userId());
                    return new MemberView(user.id(), user.email().value(), user.displayName(), member.role(),
                            member.joinedAt());
                })
                .toList();
    }

    @Transactional
    public void changeRole(UUID organizationId, OrganizationRole actorRole, UUID memberId, OrganizationRole role) {
        MemberPolicy.checkRoleChange(actorRole);
        organizations.changeRole(organizationId, memberId, role);
    }

    @Transactional
    public void remove(UUID organizationId, UUID actorId, OrganizationRole actorRole, UUID memberId) {
        OrganizationRole target = organizations.membershipOf(memberId, organizationId)
                .orElseThrow(MemberNotFoundException::new)
                .role();
        MemberPolicy.checkRemoval(actorId, actorRole, memberId, target);
        organizations.removeMember(organizationId, memberId);
    }

    @Transactional(readOnly = true)
    public List<OrganizationMembership> organizationsOf(UUID userId) {
        return organizations.membershipsOf(userId);
    }

    public record MemberView(UUID userId, String email, String displayName, OrganizationRole role, Instant joinedAt) {
    }
}
