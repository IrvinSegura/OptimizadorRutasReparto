package com.irvinsegura.routeplanner.fleet.infrastructure.persistence;

import com.irvinsegura.routeplanner.fleet.domain.model.ArchivedItem;
import com.irvinsegura.routeplanner.fleet.domain.model.Assignment;
import com.irvinsegura.routeplanner.fleet.domain.model.Catalog;
import com.irvinsegura.routeplanner.fleet.domain.model.Depot;
import com.irvinsegura.routeplanner.fleet.domain.model.Driver;
import com.irvinsegura.routeplanner.fleet.domain.model.FuelType;
import com.irvinsegura.routeplanner.fleet.domain.model.Shift;
import com.irvinsegura.routeplanner.fleet.domain.model.Vehicle;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleStatus;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.fleet.domain.model.WorkRole;
import com.irvinsegura.routeplanner.fleet.domain.port.FleetRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcFleetRepository implements FleetRepository {

    private static final String DEPOT_COLUMNS = """
            id, name, address, ST_Y(point::geometry) AS latitude, ST_X(point::geometry) AS longitude, loading_opens,
            loading_closes""";

    private static final String VEHICLE_COLUMNS = """
            id, name, plate, type, capacity, skills, depot_id, fixed_cost_cents, cost_per_km_cents, status, fuel_type,
            fuel_per_100_km, return_depot_id""";

    private static final String DRIVER_COLUMNS = """
            id, full_name, phone, license_number, license_expires_on, default_vehicle_id, max_work_minutes, work_role,
            home_depot_id""";

    private static final String POINT = "ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)::geography";

    private final JdbcClient jdbc;

    JdbcFleetRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insertDepot(Depot depot) {
        jdbc.sql("""
                        INSERT INTO depots (id, organization_id, name, address, point, loading_opens, loading_closes,
                            created_at, updated_at)
                        VALUES (:id, :organizationId, :name, :address, """ + POINT + """
                        , :opens, :closes, now(), now())
                        """)
                .params(depotParameters(depot))
                .param("organizationId", TenantContext.requireOrganizationId())
                .update();
    }

    @Override
    public void updateDepot(Depot depot) {
        jdbc.sql("""
                        UPDATE depots SET name = :name, address = :address, point = """ + POINT + """
                        , loading_opens = :opens, loading_closes = :closes, updated_at = now()
                        WHERE id = :id AND archived_at IS NULL
                        """)
                .params(depotParameters(depot))
                .update();
    }

    @Override
    public Optional<Depot> findDepot(UUID id) {
        return jdbc.sql("SELECT " + DEPOT_COLUMNS + " FROM depots WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .query(JdbcFleetRepository::mapDepot)
                .optional();
    }

    @Override
    public List<Depot> depots() {
        return jdbc.sql("SELECT " + DEPOT_COLUMNS + " FROM depots WHERE archived_at IS NULL ORDER BY name, id")
                .query(JdbcFleetRepository::mapDepot)
                .list();
    }

    @Override
    public void archiveDepot(UUID id, Instant at) {
        archive("depots", id, at);
    }

    @Override
    public void insertVehicle(Vehicle vehicle) {
        jdbc.sql("""
                        INSERT INTO vehicles (id, organization_id, name, plate, type, capacity, skills, depot_id,
                            fixed_cost_cents, cost_per_km_cents, status, fuel_type, fuel_per_100_km, return_depot_id,
                            created_at, updated_at)
                        VALUES (:id, :organizationId, :name, :plate, :type, :capacity, :skills, :depotId, :fixedCost,
                            :costPerKm, :status, :fuelType, :fuelPer100Km, :returnDepotId, now(), now())
                        """)
                .params(vehicleParameters(vehicle))
                .param("organizationId", TenantContext.requireOrganizationId())
                .update();
    }

    @Override
    public void updateVehicle(Vehicle vehicle) {
        jdbc.sql("""
                        UPDATE vehicles SET name = :name, plate = :plate, type = :type, capacity = :capacity,
                            skills = :skills, depot_id = :depotId, fixed_cost_cents = :fixedCost,
                            cost_per_km_cents = :costPerKm, status = :status, fuel_type = :fuelType,
                            fuel_per_100_km = :fuelPer100Km, return_depot_id = :returnDepotId, updated_at = now()
                        WHERE id = :id AND archived_at IS NULL
                        """)
                .params(vehicleParameters(vehicle))
                .update();
    }

    @Override
    public Optional<Vehicle> findVehicle(UUID id) {
        return jdbc.sql("SELECT " + VEHICLE_COLUMNS + " FROM vehicles WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .query(JdbcFleetRepository::mapVehicle)
                .optional();
    }

    @Override
    public Optional<Vehicle> findVehicleByPlate(String plate) {
        return jdbc.sql("SELECT " + VEHICLE_COLUMNS + " FROM vehicles WHERE plate = :plate AND archived_at IS NULL")
                .param("plate", plate)
                .query(JdbcFleetRepository::mapVehicle)
                .optional();
    }

    @Override
    public List<Vehicle> vehicles() {
        return jdbc.sql("SELECT " + VEHICLE_COLUMNS + " FROM vehicles WHERE archived_at IS NULL ORDER BY name, id")
                .query(JdbcFleetRepository::mapVehicle)
                .list();
    }

    @Override
    public void archiveVehicle(UUID id, Instant at) {
        archive("vehicles", id, at);
    }

    @Override
    public void insertDriver(Driver driver) {
        jdbc.sql("""
                        INSERT INTO drivers (id, organization_id, full_name, phone, license_number, license_expires_on,
                            default_vehicle_id, max_work_minutes, work_role, home_depot_id, created_at, updated_at)
                        VALUES (:id, :organizationId, :fullName, :phone, :licenseNumber, :licenseExpiresOn,
                            :defaultVehicleId, :maxWorkMinutes, :role, :homeDepotId, now(), now())
                        """)
                .params(driverParameters(driver))
                .param("organizationId", TenantContext.requireOrganizationId())
                .update();
        replaceShifts(driver);
    }

    @Override
    public void updateDriver(Driver driver) {
        jdbc.sql("""
                        UPDATE drivers SET full_name = :fullName, phone = :phone, license_number = :licenseNumber,
                            license_expires_on = :licenseExpiresOn, default_vehicle_id = :defaultVehicleId,
                            max_work_minutes = :maxWorkMinutes, work_role = :role, home_depot_id = :homeDepotId,
                            updated_at = now()
                        WHERE id = :id AND archived_at IS NULL
                        """)
                .params(driverParameters(driver))
                .update();
        replaceShifts(driver);
    }

    @Override
    public Optional<Driver> findDriver(UUID id) {
        return loadDrivers("WHERE id = :id AND archived_at IS NULL", Map.of("id", id)).stream().findFirst();
    }

    @Override
    public List<Driver> drivers() {
        return loadDrivers("WHERE archived_at IS NULL ORDER BY full_name, id", Map.of());
    }

    @Override
    public void archiveDriver(UUID id, Instant at) {
        archive("drivers", id, at);
    }

    @Override
    public Optional<List<Assignment>> availability(LocalDate date) {
        boolean saved = jdbc.sql("SELECT count(*) FROM availability_days WHERE service_date = :date")
                .param("date", date)
                .query(Long.class)
                .single() > 0;
        if (!saved) {
            return Optional.empty();
        }
        return Optional.of(jdbc.sql("""
                        SELECT vehicle_id, driver_id, starts, ends, notes FROM daily_availability
                        WHERE service_date = :date ORDER BY starts, vehicle_id
                        """)
                .param("date", date)
                .query((rs, row) -> new Assignment(rs.getObject("vehicle_id", UUID.class),
                        rs.getObject("driver_id", UUID.class), rs.getObject("starts", LocalTime.class),
                        rs.getObject("ends", LocalTime.class), rs.getString("notes")))
                .list());
    }

    @Override
    public void replaceAvailability(LocalDate date, List<Assignment> assignments) {
        UUID organizationId = TenantContext.requireOrganizationId();
        // The day row records that someone decided, even when no vehicle goes out (a holiday)
        jdbc.sql("""
                        INSERT INTO availability_days (organization_id, service_date, saved_at)
                        VALUES (:organizationId, :date, now())
                        ON CONFLICT (organization_id, service_date) DO UPDATE SET saved_at = EXCLUDED.saved_at
                        """)
                .param("organizationId", organizationId)
                .param("date", date)
                .update();
        jdbc.sql("DELETE FROM daily_availability WHERE service_date = :date").param("date", date).update();
        for (Assignment assignment : assignments) {
            jdbc.sql("""
                            INSERT INTO daily_availability (organization_id, service_date, vehicle_id, driver_id, starts,
                                ends, notes)
                            VALUES (:organizationId, :date, :vehicleId, :driverId, :starts, :ends, :notes)
                            """)
                    .param("organizationId", organizationId)
                    .param("date", date)
                    .param("vehicleId", assignment.vehicleId())
                    .param("driverId", assignment.driverId())
                    .param("starts", assignment.starts())
                    .param("ends", assignment.ends())
                    .param("notes", assignment.notes())
                    .update();
        }
    }

    // Every archived item with what stands in the way of bringing it back
    private static final String ARCHIVED = """
            SELECT * FROM (
                SELECT 'DEPOT' AS catalog, d.id, d.name, NULL AS detail, d.archived_at, FALSE AS depot_archived,
                    FALSE AS plate_taken
                FROM depots d WHERE d.archived_at IS NOT NULL
                UNION ALL
                SELECT 'VEHICLE', v.id, v.name, v.plate, v.archived_at,
                    EXISTS (SELECT 1 FROM depots d WHERE d.id IN (v.depot_id, v.return_depot_id)
                        AND d.archived_at IS NOT NULL),
                    EXISTS (SELECT 1 FROM vehicles o WHERE o.plate = v.plate AND o.archived_at IS NULL)
                FROM vehicles v WHERE v.archived_at IS NOT NULL
                UNION ALL
                SELECT 'DRIVER', r.id, r.full_name, r.phone, r.archived_at, FALSE, FALSE
                FROM drivers r WHERE r.archived_at IS NOT NULL
            ) a
            """;

    @Override
    public List<ArchivedItem> archived(int limit) {
        return jdbc.sql(ARCHIVED + "ORDER BY a.archived_at DESC, a.id LIMIT :limit")
                .param("limit", limit)
                .query(JdbcFleetRepository::archivedItem)
                .list();
    }

    @Override
    public Optional<ArchivedItem> findArchived(Catalog catalog, UUID id) {
        return jdbc.sql(ARCHIVED + "WHERE a.catalog = :catalog AND a.id = :id")
                .param("catalog", catalog.name())
                .param("id", id)
                .query(JdbcFleetRepository::archivedItem)
                .optional();
    }

    @Override
    public void restore(Catalog catalog, UUID id) {
        String table = switch (catalog) {
            case DEPOT -> "depots";
            case VEHICLE -> "vehicles";
            case DRIVER -> "drivers";
        };
        jdbc.sql("UPDATE " + table + " SET archived_at = NULL WHERE id = :id AND archived_at IS NOT NULL")
                .param("id", id)
                .update();
    }

    private static ArchivedItem archivedItem(ResultSet rs, int row) throws SQLException {
        return new ArchivedItem(Catalog.valueOf(rs.getString("catalog")), rs.getObject("id", UUID.class),
                rs.getString("name"), rs.getString("detail"), rs.getTimestamp("archived_at").toInstant(),
                rs.getBoolean("depot_archived"), rs.getBoolean("plate_taken"));
    }

    private void archive(String table, UUID id, Instant at) {
        // The table name comes from this class, never from a request
        jdbc.sql("UPDATE " + table + " SET archived_at = :at WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
    }

    private void replaceShifts(Driver driver) {
        jdbc.sql("DELETE FROM driver_shifts WHERE driver_id = :id").param("id", driver.id()).update();
        UUID organizationId = TenantContext.requireOrganizationId();
        driver.shifts().forEach((day, shift) -> jdbc.sql("""
                        INSERT INTO driver_shifts (organization_id, driver_id, weekday, starts, ends)
                        VALUES (:organizationId, :driverId, :weekday, :starts, :ends)
                        """)
                .param("organizationId", organizationId)
                .param("driverId", driver.id())
                .param("weekday", day.getValue())
                .param("starts", shift.starts())
                .param("ends", shift.ends())
                .update());
    }

    private List<Driver> loadDrivers(String condition, Map<String, ?> params) {
        List<DriverRow> rows = jdbc.sql("SELECT " + DRIVER_COLUMNS + " FROM drivers " + condition)
                .params(params)
                .query(JdbcFleetRepository::mapDriver)
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, Map<DayOfWeek, Shift>> shifts = new HashMap<>();
        jdbc.sql("SELECT driver_id, weekday, starts, ends FROM driver_shifts WHERE driver_id = ANY(:ids)")
                .param("ids", rows.stream().map(DriverRow::id).toArray(UUID[]::new))
                .query(rs -> {
                    shifts.computeIfAbsent(rs.getObject("driver_id", UUID.class), id -> new EnumMap<>(DayOfWeek.class))
                            .put(DayOfWeek.of(rs.getInt("weekday")), new Shift(rs.getObject("starts", LocalTime.class),
                                    rs.getObject("ends", LocalTime.class)));
                });
        return rows.stream().map(row -> row.toDriver(shifts.getOrDefault(row.id(), Map.of()))).toList();
    }

    private static Map<String, Object> depotParameters(Depot depot) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", depot.id());
        params.put("name", depot.name());
        params.put("address", depot.address());
        params.put("latitude", depot.point().latitude());
        params.put("longitude", depot.point().longitude());
        params.put("opens", depot.loadingOpens());
        params.put("closes", depot.loadingCloses());
        return params;
    }

    private static Map<String, Object> vehicleParameters(Vehicle vehicle) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", vehicle.id());
        params.put("name", vehicle.name());
        params.put("plate", vehicle.plate());
        params.put("type", vehicle.type().name());
        params.put("capacity", vehicle.capacity().toArray(Long[]::new));
        params.put("skills", vehicle.skills().stream().map(Enum::name).sorted().toArray(String[]::new));
        params.put("depotId", vehicle.depotId());
        params.put("fixedCost", vehicle.fixedCostCents());
        params.put("costPerKm", vehicle.costPerKmCents());
        params.put("status", vehicle.status().name());
        params.put("fuelType", vehicle.fuelType().name());
        params.put("fuelPer100Km", vehicle.fuelPer100Km());
        params.put("returnDepotId", vehicle.returnDepotId());
        return params;
    }

    private static Map<String, Object> driverParameters(Driver driver) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", driver.id());
        params.put("fullName", driver.fullName());
        params.put("phone", driver.phone());
        params.put("licenseNumber", driver.licenseNumber());
        params.put("licenseExpiresOn", driver.licenseExpiresOn());
        params.put("defaultVehicleId", driver.defaultVehicleId());
        params.put("maxWorkMinutes", driver.maxWorkMinutes());
        params.put("role", driver.role().name());
        params.put("homeDepotId", driver.homeDepotId());
        return params;
    }

    private static Depot mapDepot(ResultSet rs, int row) throws SQLException {
        return new Depot(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("address"),
                new GeoPoint(rs.getDouble("latitude"), rs.getDouble("longitude")),
                rs.getObject("loading_opens", LocalTime.class), rs.getObject("loading_closes", LocalTime.class));
    }

    private static Vehicle mapVehicle(ResultSet rs, int row) throws SQLException {
        return new Vehicle(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("plate"),
                VehicleType.valueOf(rs.getString("type")), longs(rs.getArray("capacity")),
                Arrays.stream((String[]) rs.getArray("skills").getArray())
                        .map(VehicleSkill::valueOf)
                        .collect(Collectors.toSet()),
                rs.getObject("depot_id", UUID.class), (Long) rs.getObject("fixed_cost_cents"),
                (Long) rs.getObject("cost_per_km_cents"), VehicleStatus.valueOf(rs.getString("status")),
                FuelType.valueOf(rs.getString("fuel_type")), rs.getBigDecimal("fuel_per_100_km"),
                rs.getObject("return_depot_id", UUID.class));
    }

    private static DriverRow mapDriver(ResultSet rs, int row) throws SQLException {
        return new DriverRow(rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("phone"),
                rs.getString("license_number"), rs.getObject("license_expires_on", LocalDate.class),
                rs.getObject("default_vehicle_id", UUID.class), rs.getInt("max_work_minutes"),
                WorkRole.valueOf(rs.getString("work_role")), rs.getObject("home_depot_id", UUID.class));
    }

    static List<Long> longs(Array array) throws SQLException {
        List<Long> values = new ArrayList<>();
        for (Object value : (Object[]) array.getArray()) {
            values.add(((Number) value).longValue());
        }
        return values;
    }

    private record DriverRow(UUID id, String fullName, String phone, String licenseNumber, LocalDate licenseExpiresOn,
            UUID defaultVehicleId, int maxWorkMinutes, WorkRole role, UUID homeDepotId) {

        Driver toDriver(Map<DayOfWeek, Shift> shifts) {
            return new Driver(id, fullName, phone, licenseNumber, licenseExpiresOn, defaultVehicleId, maxWorkMinutes,
                    shifts, role, homeDepotId);
        }
    }
}
