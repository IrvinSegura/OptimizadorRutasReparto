package com.irvinsegura.routeplanner.organizations.application;

import com.irvinsegura.routeplanner.organizations.domain.model.CapacityDimension;
import com.irvinsegura.routeplanner.organizations.domain.model.Organization;
import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationNotFoundException;
import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationSettings;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationRepository;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationSettingsRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The organization the caller works in and its operating settings. Callers bind the organization before calling:
 * the settings row is only visible inside its own organization's scope.
 */
@Service
public class OrganizationSettingsService {

    private final OrganizationRepository organizations;
    private final OrganizationSettingsRepository settings;
    private final Clock clock;

    OrganizationSettingsService(OrganizationRepository organizations, OrganizationSettingsRepository settings,
            Clock clock) {
        this.organizations = organizations;
        this.settings = settings;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OrganizationView get(UUID organizationId) {
        return OrganizationView.of(loadOrganization(organizationId), loadSettings(organizationId));
    }

    @Transactional
    public OrganizationView update(UUID organizationId, UpdateSettingsCommand command) {
        Organization organization = loadOrganization(organizationId);
        loadSettings(organizationId);
        Instant now = clock.instant();
        OrganizationSettings updated = new OrganizationSettings(organizationId,
                OrganizationSettings.zone(command.timeZone()),
                OrganizationSettings.currency(command.currency()),
                OrganizationSettings.locale(command.locale()),
                command.capacityDimensions(),
                command.costPerKmCents(),
                command.costPerHourCents(),
                command.vehicleFixedCostCents(),
                command.geofenceRadiusMeters(),
                command.windowToleranceMinutes(),
                command.requirePhoto(),
                command.requireSignature(),
                command.cashOnDelivery(),
                command.locationRetentionDays(),
                now);
        settings.update(updated);
        return OrganizationView.of(organization, updated);
    }

    private Organization loadOrganization(UUID organizationId) {
        return organizations.findById(organizationId).orElseThrow(OrganizationNotFoundException::new);
    }

    // Another organization's settings are invisible under row-level security, so they look missing, not forbidden
    private OrganizationSettings loadSettings(UUID organizationId) {
        return settings.find(organizationId).orElseThrow(OrganizationNotFoundException::new);
    }

    public record UpdateSettingsCommand(
            String timeZone,
            String currency,
            String locale,
            List<CapacityDimension> capacityDimensions,
            long costPerKmCents,
            long costPerHourCents,
            long vehicleFixedCostCents,
            int geofenceRadiusMeters,
            int windowToleranceMinutes,
            boolean requirePhoto,
            boolean requireSignature,
            boolean cashOnDelivery,
            int locationRetentionDays) {
    }

    public record OrganizationView(
            UUID id,
            String name,
            Instant createdAt,
            String timeZone,
            String currency,
            String locale,
            List<CapacityDimension> capacityDimensions,
            long costPerKmCents,
            long costPerHourCents,
            long vehicleFixedCostCents,
            int geofenceRadiusMeters,
            int windowToleranceMinutes,
            boolean requirePhoto,
            boolean requireSignature,
            boolean cashOnDelivery,
            int locationRetentionDays,
            Instant updatedAt) {

        static OrganizationView of(Organization organization, OrganizationSettings settings) {
            return new OrganizationView(organization.id(), organization.name(), organization.createdAt(),
                    settings.timeZone().getId(), settings.currency().getCurrencyCode(),
                    settings.locale().toLanguageTag(), settings.capacityDimensions(), settings.costPerKmCents(),
                    settings.costPerHourCents(), settings.vehicleFixedCostCents(), settings.geofenceRadiusMeters(),
                    settings.windowToleranceMinutes(), settings.requirePhoto(), settings.requireSignature(),
                    settings.cashOnDelivery(), settings.locationRetentionDays(), settings.updatedAt());
        }
    }
}
