package com.irvinsegura.routeplanner.organizations.infrastructure.persistence;

import com.irvinsegura.routeplanner.organizations.domain.model.Organization;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationRepository;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrganizationRepository implements OrganizationRepository {

    private final JdbcClient jdbc;

    JdbcOrganizationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Organization organization) {
        jdbc.sql("INSERT INTO organizations (id, name, created_at) VALUES (:id, :name, :createdAt)")
                .param("id", organization.id())
                .param("name", organization.name())
                .param("createdAt", Timestamp.from(organization.createdAt()))
                .update();
    }

    @Override
    public Optional<Organization> findById(UUID id) {
        return jdbc.sql("SELECT id, name, created_at FROM organizations WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> new Organization(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    @Override
    public List<UUID> allIds() {
        return jdbc.sql("SELECT id FROM organizations ORDER BY id").query(UUID.class).list();
    }

    @Override
    public Optional<String> contactPhone(UUID id) {
        return jdbc.sql("SELECT contact_phone FROM organizations WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> Optional.ofNullable(rs.getString("contact_phone")))
                .optional()
                .flatMap(phone -> phone);
    }

    @Override
    public void changeContactPhone(UUID id, String phone) {
        jdbc.sql("UPDATE organizations SET contact_phone = :phone WHERE id = :id")
                .param("id", id)
                .param("phone", phone)
                .update();
    }

    @Override
    public BrandRow brand(UUID id) {
        return jdbc.sql("SELECT brand_color, logo_key FROM organizations WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> new BrandRow(rs.getString("brand_color"), rs.getString("logo_key")))
                .optional()
                .orElse(new BrandRow(null, null));
    }

    @Override
    public void changeBrandColor(UUID id, String color) {
        jdbc.sql("UPDATE organizations SET brand_color = :color WHERE id = :id")
                .param("id", id)
                .param("color", color)
                .update();
    }

    @Override
    public void changeLogoKey(UUID id, String logoKey) {
        jdbc.sql("UPDATE organizations SET logo_key = :logoKey WHERE id = :id")
                .param("id", id)
                .param("logoKey", logoKey)
                .update();
    }

    @Override
    public void rename(UUID id, String name) {
        jdbc.sql("UPDATE organizations SET name = :name WHERE id = :id")
                .param("id", id)
                .param("name", name)
                .update();
    }
}
