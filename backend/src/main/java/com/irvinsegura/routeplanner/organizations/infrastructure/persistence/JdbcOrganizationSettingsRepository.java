package com.irvinsegura.routeplanner.organizations.infrastructure.persistence;

import com.irvinsegura.routeplanner.organizations.domain.model.CapacityDimension;
import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationSettings;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationSettingsRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Currency;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrganizationSettingsRepository implements OrganizationSettingsRepository {

    private static final String COLUMNS = """
            organization_id, time_zone, currency, locale, capacity_dimensions, cost_per_km, cost_per_hour,
            vehicle_fixed_cost, geofence_radius_m, window_tolerance_min, require_photo, require_signature,
            cash_on_delivery, location_retention_days, updated_at""";

    private final JdbcClient jdbc;

    JdbcOrganizationSettingsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertForNewOrganization(OrganizationSettings settings) {
        // Transaction-local, like the binding the transaction manager makes: it ends with this transaction. The id is
        // the one sign-up just generated, never one taken from a request
        jdbc.sql("SELECT set_config('app.organization_id', :organizationId, true)")
                .param("organizationId", settings.organizationId().toString())
                .query(String.class)
                .single();
        jdbc.sql("""
                        INSERT INTO organization_settings (organization_id, time_zone, currency, locale,
                            capacity_dimensions, cost_per_km, cost_per_hour, vehicle_fixed_cost, geofence_radius_m,
                            window_tolerance_min, require_photo, require_signature, cash_on_delivery,
                            location_retention_days, updated_at)
                        VALUES (:organizationId, :timeZone, :currency, :locale, :capacityDimensions, :costPerKm,
                            :costPerHour, :vehicleFixedCost, :geofenceRadius, :windowTolerance, :requirePhoto,
                            :requireSignature, :cashOnDelivery, :locationRetentionDays, :updatedAt)
                        """)
                .params(parameters(settings))
                .update();
    }

    @Override
    public Optional<OrganizationSettings> find(UUID organizationId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM organization_settings WHERE organization_id = :organizationId")
                .param("organizationId", organizationId)
                .query(JdbcOrganizationSettingsRepository::map)
                .optional();
    }

    @Override
    public void update(OrganizationSettings settings) {
        jdbc.sql("""
                        UPDATE organization_settings
                        SET time_zone = :timeZone, currency = :currency, locale = :locale,
                            capacity_dimensions = :capacityDimensions, cost_per_km = :costPerKm,
                            cost_per_hour = :costPerHour, vehicle_fixed_cost = :vehicleFixedCost,
                            geofence_radius_m = :geofenceRadius, window_tolerance_min = :windowTolerance,
                            require_photo = :requirePhoto, require_signature = :requireSignature,
                            cash_on_delivery = :cashOnDelivery, location_retention_days = :locationRetentionDays,
                            updated_at = :updatedAt
                        WHERE organization_id = :organizationId
                        """)
                .params(parameters(settings))
                .update();
    }

    private static Map<String, Object> parameters(OrganizationSettings settings) {
        return Map.ofEntries(
                Map.entry("organizationId", settings.organizationId()),
                Map.entry("timeZone", settings.timeZone().getId()),
                Map.entry("currency", settings.currency().getCurrencyCode()),
                Map.entry("locale", settings.locale().toLanguageTag()),
                // A String[] is sent as a PostgreSQL text[]
                Map.entry("capacityDimensions",
                        settings.capacityDimensions().stream().map(Enum::name).toArray(String[]::new)),
                Map.entry("costPerKm", settings.costPerKmCents()),
                Map.entry("costPerHour", settings.costPerHourCents()),
                Map.entry("vehicleFixedCost", settings.vehicleFixedCostCents()),
                Map.entry("geofenceRadius", settings.geofenceRadiusMeters()),
                Map.entry("windowTolerance", settings.windowToleranceMinutes()),
                Map.entry("requirePhoto", settings.requirePhoto()),
                Map.entry("requireSignature", settings.requireSignature()),
                Map.entry("cashOnDelivery", settings.cashOnDelivery()),
                Map.entry("locationRetentionDays", settings.locationRetentionDays()),
                Map.entry("updatedAt", Timestamp.from(settings.updatedAt())));
    }

    private static OrganizationSettings map(ResultSet rs, int row) throws SQLException {
        return new OrganizationSettings(
                rs.getObject("organization_id", UUID.class),
                ZoneId.of(rs.getString("time_zone")),
                Currency.getInstance(rs.getString("currency")),
                Locale.forLanguageTag(rs.getString("locale")),
                Arrays.stream((String[]) rs.getArray("capacity_dimensions").getArray())
                        .map(CapacityDimension::valueOf)
                        .toList(),
                rs.getLong("cost_per_km"),
                rs.getLong("cost_per_hour"),
                rs.getLong("vehicle_fixed_cost"),
                rs.getInt("geofence_radius_m"),
                rs.getInt("window_tolerance_min"),
                rs.getBoolean("require_photo"),
                rs.getBoolean("require_signature"),
                rs.getBoolean("cash_on_delivery"),
                rs.getInt("location_retention_days"),
                rs.getTimestamp("updated_at").toInstant());
    }
}
