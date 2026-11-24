package com.irvinsegura.routeplanner.organizations.domain.port;

import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationSettings;
import java.util.Optional;
import java.util.UUID;

/**
 * Settings are protected by row-level security: only the organization bound to the transaction can read or write
 * its own row.
 */
public interface OrganizationSettingsRepository {

    /**
     * Saves the first settings of an organization created in this transaction. Sign-up runs before any organization
     * is bound, so this scopes the rest of the transaction to the new organization.
     */
    void insertForNewOrganization(OrganizationSettings settings);

    Optional<OrganizationSettings> find(UUID organizationId);

    void update(OrganizationSettings settings);
}
