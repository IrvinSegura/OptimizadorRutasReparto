package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;

public class InvalidInvitationRoleException extends DomainException {

    public InvalidInvitationRoleException() {
        super("INVALID_INVITATION_ROLE",
                "Invite people as ADMIN, DISPATCHER or VIEWER; an organization has one owner");
    }
}
