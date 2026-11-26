package com.irvinsegura.routeplanner.identity.domain.model;

import static com.irvinsegura.routeplanner.organizations.OrganizationRole.ADMIN;
import static com.irvinsegura.routeplanner.organizations.OrganizationRole.DISPATCHER;
import static com.irvinsegura.routeplanner.organizations.OrganizationRole.OWNER;
import static com.irvinsegura.routeplanner.organizations.OrganizationRole.VIEWER;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class MemberPolicyTest {

    private static final UUID ME = UUID.randomUUID();
    private static final UUID SOMEONE = UUID.randomUUID();

    @Test
    void theOwnerInvitesAdminsAndDispatchersButNoOtherOwner() {
        assertThatCode(() -> MemberPolicy.checkInvite(OWNER, ADMIN)).doesNotThrowAnyException();
        assertThatCode(() -> MemberPolicy.checkInvite(OWNER, DISPATCHER)).doesNotThrowAnyException();
        assertThatThrownBy(() -> MemberPolicy.checkInvite(OWNER, OWNER))
                .isInstanceOf(MemberActionNotAllowedException.class);
    }

    @Test
    void anAdminOnlyInvitesOperationalRolesAndADispatcherNobody() {
        assertThatCode(() -> MemberPolicy.checkInvite(ADMIN, DISPATCHER)).doesNotThrowAnyException();
        assertThatThrownBy(() -> MemberPolicy.checkInvite(ADMIN, ADMIN))
                .isInstanceOf(MemberActionNotAllowedException.class);
        assertThatThrownBy(() -> MemberPolicy.checkInvite(DISPATCHER, DISPATCHER))
                .isInstanceOf(MemberActionNotAllowedException.class);
    }

    @Test
    void membersAreRemovedFromAboveAndNeverByThemselves() {
        assertThatCode(() -> MemberPolicy.checkRemoval(ME, OWNER, SOMEONE, ADMIN)).doesNotThrowAnyException();
        assertThatCode(() -> MemberPolicy.checkRemoval(ME, ADMIN, SOMEONE, DISPATCHER)).doesNotThrowAnyException();
        assertThatThrownBy(() -> MemberPolicy.checkRemoval(ME, ADMIN, SOMEONE, ADMIN))
                .isInstanceOf(MemberActionNotAllowedException.class);
        assertThatThrownBy(() -> MemberPolicy.checkRemoval(ME, ADMIN, SOMEONE, OWNER))
                .isInstanceOf(MemberActionNotAllowedException.class);
        assertThatThrownBy(() -> MemberPolicy.checkRemoval(ME, OWNER, ME, OWNER))
                .isInstanceOf(MemberActionNotAllowedException.class);
    }

    @Test
    void onlyTheOwnerChangesRoles() {
        assertThatCode(() -> MemberPolicy.checkRoleChange(OWNER)).doesNotThrowAnyException();
        assertThatThrownBy(() -> MemberPolicy.checkRoleChange(ADMIN))
                .isInstanceOf(MemberActionNotAllowedException.class);
    }

    @Test
    void viewersOnlyLookAndAdminsCanBringThemInAndOut() {
        assertThatCode(() -> MemberPolicy.checkInvite(ADMIN, VIEWER)).doesNotThrowAnyException();
        assertThatCode(() -> MemberPolicy.checkRemoval(ME, ADMIN, SOMEONE, VIEWER)).doesNotThrowAnyException();
        assertThatThrownBy(() -> MemberPolicy.checkInvite(VIEWER, VIEWER))
                .isInstanceOf(MemberActionNotAllowedException.class);
        assertThatThrownBy(() -> MemberPolicy.checkRemoval(ME, DISPATCHER, SOMEONE, VIEWER))
                .isInstanceOf(MemberActionNotAllowedException.class);
        assertThatThrownBy(() -> MemberPolicy.checkRoleChange(DISPATCHER))
                .isInstanceOf(MemberActionNotAllowedException.class);
    }
}
