package com.irvinsegura.routeplanner.organizations.domain.port;

import com.irvinsegura.routeplanner.organizations.domain.model.Organization;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository {

    void insert(Organization organization);

    Optional<Organization> findById(UUID id);

    List<UUID> allIds();

    Optional<String> contactPhone(UUID id);

    /**
     * @param phone null clears it
     */
    void changeContactPhone(UUID id, String phone);

    void rename(UUID id, String name);

    /**
     * The brand color and the storage key of the logo; both null until someone sets them.
     */
    BrandRow brand(UUID id);

    /**
     * @param color null clears it
     */
    void changeBrandColor(UUID id, String color);

    /**
     * @param logoKey null removes the logo
     */
    void changeLogoKey(UUID id, String logoKey);

    record BrandRow(String color, String logoKey) {
    }
}
