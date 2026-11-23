package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import java.util.UUID;

/**
 * Who may manage the team. The owner manages everyone; an admin brings in and removes dispatchers and viewers, so an
 * admin can never make or unmake another admin. Dispatchers and viewers manage nobody. Nobody removes themselves
 * here or touches the owner.
 */
public final class MemberPolicy {

    private MemberPolicy() {
    }

    public static void checkInvite(OrganizationRole actor, OrganizationRole invitedRole) {
        boolean allowed = switch (actor) {
            case OWNER -> invitedRole != OrganizationRole.OWNER;
            case ADMIN -> isOperational(invitedRole);
            case DISPATCHER, VIEWER -> false;
        };
        if (!allowed) {
            throw new MemberActionNotAllowedException("Your role cannot invite someone as " + invitedRole);
        }
    }

    public static void checkRoleChange(OrganizationRole actor) {
        if (actor != OrganizationRole.OWNER) {
            throw new MemberActionNotAllowedException("Only the owner changes roles");
        }
    }

    public static void checkRemoval(UUID actorId, OrganizationRole actor, UUID targetId, OrganizationRole target) {
        if (actorId.equals(targetId)) {
            throw new MemberActionNotAllowedException("You cannot remove yourself");
        }
        boolean allowed = switch (actor) {
            case OWNER -> target != OrganizationRole.OWNER;
            case ADMIN -> isOperational(target);
            case DISPATCHER, VIEWER -> false;
        };
        if (!allowed) {
            throw new MemberActionNotAllowedException("Your role cannot remove this member");
        }
    }

    private static boolean isOperational(OrganizationRole role) {
        return role == OrganizationRole.DISPATCHER || role == OrganizationRole.VIEWER;
    }
}
