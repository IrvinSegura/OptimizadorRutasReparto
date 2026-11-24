package com.irvinsegura.routeplanner.organizations.infrastructure.persistence;

import com.irvinsegura.routeplanner.organizations.Member;
import com.irvinsegura.routeplanner.organizations.Membership;
import com.irvinsegura.routeplanner.organizations.OrganizationMembership;
import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import com.irvinsegura.routeplanner.organizations.domain.port.MemberRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Memberships are read before an organization is bound (sign-in, choosing an organization), so the table has no
 * row-level security; every query here filters by the user or the organization it was given.
 */
@Repository
class JdbcMemberRepository implements MemberRepository {

    private final JdbcClient jdbc;

    JdbcMemberRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(UUID organizationId, UUID userId, OrganizationRole role, Instant now) {
        jdbc.sql("""
                        INSERT INTO organization_members (organization_id, user_id, role, created_at)
                        VALUES (:organizationId, :userId, :role, :createdAt)
                        """)
                .param("organizationId", organizationId)
                .param("userId", userId)
                .param("role", role.name())
                .param("createdAt", Timestamp.from(now))
                .update();
    }

    @Override
    public Optional<Membership> findOldestOf(UUID userId) {
        return jdbc.sql("""
                        SELECT organization_id, role FROM organization_members
                        WHERE user_id = :userId
                        ORDER BY created_at, organization_id
                        LIMIT 1
                        """)
                .param("userId", userId)
                .query(JdbcMemberRepository::map)
                .optional();
    }

    @Override
    public Optional<Membership> find(UUID userId, UUID organizationId) {
        return jdbc.sql("""
                        SELECT organization_id, role FROM organization_members
                        WHERE user_id = :userId AND organization_id = :organizationId
                        """)
                .param("userId", userId)
                .param("organizationId", organizationId)
                .query(JdbcMemberRepository::map)
                .optional();
    }

    @Override
    public List<Member> list(UUID organizationId) {
        return jdbc.sql("""
                        SELECT user_id, role, created_at FROM organization_members
                        WHERE organization_id = :organizationId
                        ORDER BY created_at, user_id
                        """)
                .param("organizationId", organizationId)
                .query((rs, row) -> new Member(rs.getObject("user_id", UUID.class),
                        OrganizationRole.valueOf(rs.getString("role")), rs.getTimestamp("created_at").toInstant()))
                .list();
    }

    @Override
    public List<OrganizationMembership> membershipsOf(UUID userId) {
        return jdbc.sql("""
                        SELECT m.organization_id, o.name, m.role
                        FROM organization_members m JOIN organizations o ON o.id = m.organization_id
                        WHERE m.user_id = :userId
                        ORDER BY m.created_at, m.organization_id
                        """)
                .param("userId", userId)
                .query((rs, row) -> new OrganizationMembership(rs.getObject("organization_id", UUID.class),
                        rs.getString("name"), OrganizationRole.valueOf(rs.getString("role"))))
                .list();
    }

    @Override
    public void changeRole(UUID organizationId, UUID userId, OrganizationRole role) {
        jdbc.sql("""
                        UPDATE organization_members SET role = :role
                        WHERE organization_id = :organizationId AND user_id = :userId
                        """)
                .param("role", role.name())
                .param("organizationId", organizationId)
                .param("userId", userId)
                .update();
    }

    @Override
    public void remove(UUID organizationId, UUID userId) {
        jdbc.sql("DELETE FROM organization_members WHERE organization_id = :organizationId AND user_id = :userId")
                .param("organizationId", organizationId)
                .param("userId", userId)
                .update();
    }

    private static Membership map(ResultSet rs, int row) throws SQLException {
        return new Membership(rs.getObject("organization_id", UUID.class),
                OrganizationRole.valueOf(rs.getString("role")));
    }
}
