package com.irvinsegura.routeplanner.customers.infrastructure.persistence;

import com.irvinsegura.routeplanner.customers.domain.model.Address;
import com.irvinsegura.routeplanner.customers.domain.model.CustomerLocation;
import com.irvinsegura.routeplanner.customers.domain.model.DeliveryPreferences;
import com.irvinsegura.routeplanner.customers.domain.model.GeocodeStatus;
import com.irvinsegura.routeplanner.customers.domain.model.WeeklyWindows;
import com.irvinsegura.routeplanner.customers.domain.port.LocationRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLocationRepository implements LocationRepository {

    private static final String COLUMNS = """
            l.id, l.customer_id, l.label, l.address_line, l.neighborhood, l.postal_code, l.city, l.state,
            ST_Y(l.point::geometry) AS latitude, ST_X(l.point::geometry) AS longitude, l.geocode_status,
            l.geocode_confidence, l.service_seconds, l.access_notes, l.required_skills, l.preferred_driver_id,
            l.preferred_window_opens, l.preferred_window_closes""";

    private final JdbcClient jdbc;

    JdbcLocationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(CustomerLocation location) {
        jdbc.sql("""
                        INSERT INTO customer_locations (id, organization_id, customer_id, label, address_line,
                            neighborhood, postal_code, city, state, point, geocode_status, geocode_confidence,
                            service_seconds, access_notes, required_skills, preferred_driver_id, preferred_window_opens,
                            preferred_window_closes, created_at, updated_at)
                        VALUES (:id, :organizationId, :customerId, :label, :line, :neighborhood, :postalCode, :city,
                            :state, """ + POINT + """
                            , :status, :confidence, :serviceSeconds, :accessNotes, :skills, :preferredDriverId,
                            CAST(:preferredOpens AS time), CAST(:preferredCloses AS time), now(), now())
                        """)
                .params(parameters(location))
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("customerId", location.customerId())
                .update();
        replaceWindows(location);
    }

    @Override
    public void update(CustomerLocation location) {
        jdbc.sql("""
                        UPDATE customer_locations
                        SET label = :label, address_line = :line, neighborhood = :neighborhood,
                            postal_code = :postalCode, city = :city, state = :state, point = """ + POINT + """
                        , geocode_status = :status, geocode_confidence = :confidence,
                            service_seconds = :serviceSeconds, access_notes = :accessNotes, required_skills = :skills,
                            preferred_driver_id = :preferredDriverId,
                            preferred_window_opens = CAST(:preferredOpens AS time),
                            preferred_window_closes = CAST(:preferredCloses AS time), updated_at = now()
                        WHERE id = :id
                        """)
                .params(parameters(location))
                .update();
        replaceWindows(location);
    }

    @Override
    public Optional<CustomerLocation> findById(UUID id) {
        return load("WHERE l.id = :id AND l.archived_at IS NULL", Map.of("id", id)).stream().findFirst();
    }

    @Override
    public List<CustomerLocation> findByCustomer(UUID customerId) {
        return load("WHERE l.customer_id = :customerId AND l.archived_at IS NULL ORDER BY l.created_at, l.id",
                Map.of("customerId", customerId));
    }

    @Override
    public Map<UUID, CustomerLocation> mainLocations(Collection<UUID> customerIds) {
        if (customerIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CustomerLocation> main = new LinkedHashMap<>();
        for (CustomerLocation location : load("""
                WHERE l.customer_id = ANY(:customerIds) AND l.archived_at IS NULL
                ORDER BY l.created_at, l.id""", Map.of("customerIds", customerIds.toArray(UUID[]::new)))) {
            main.putIfAbsent(location.customerId(), location);
        }
        return main;
    }

    @Override
    public List<CustomerLocation> findByIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return load("WHERE l.id = ANY(:ids)", Map.of("ids", ids.toArray(UUID[]::new)));
    }

    @Override
    public List<CustomerLocation> active(Collection<UUID> ids) {
        if (ids != null && ids.isEmpty()) {
            return List.of();
        }
        String among = ids == null ? "" : " AND l.id = ANY(:ids)";
        return load("""
                JOIN customers c ON c.id = l.customer_id AND c.archived_at IS NULL
                WHERE l.archived_at IS NULL""" + among + " ORDER BY l.created_at, l.id",
                ids == null ? Map.of() : Map.of("ids", ids.toArray(UUID[]::new)));
    }

    @Override
    public List<CustomerLocation> needingReview(int limit) {
        return load("""
                JOIN customers c ON c.id = l.customer_id AND c.archived_at IS NULL
                WHERE l.geocode_status = 'NEEDS_REVIEW' AND l.archived_at IS NULL
                ORDER BY l.created_at, l.id
                LIMIT :limit""", Map.of("limit", limit));
    }

    @Override
    public int countNeedingReview() {
        return jdbc.sql("""
                        SELECT count(*) FROM customer_locations l
                        JOIN customers c ON c.id = l.customer_id AND c.archived_at IS NULL
                        WHERE l.geocode_status = 'NEEDS_REVIEW' AND l.archived_at IS NULL
                        """)
                .query(Integer.class)
                .single();
    }

    @Override
    public void archive(UUID id, Instant at) {
        jdbc.sql("UPDATE customer_locations SET archived_at = :at WHERE id = :id AND archived_at IS NULL")
                .param("id", id)
                .param("at", Timestamp.from(at))
                .update();
    }

    // Null coordinates leave the point empty; the casts tell PostgreSQL the type of a null parameter
    private static final String POINT = """
            CASE WHEN CAST(:latitude AS double precision) IS NULL THEN NULL
                 ELSE ST_SetSRID(ST_MakePoint(CAST(:longitude AS double precision),
                     CAST(:latitude AS double precision)), 4326)::geography END""";

    private void replaceWindows(CustomerLocation location) {
        jdbc.sql("DELETE FROM location_time_windows WHERE location_id = :id").param("id", location.id()).update();
        List<Integer> weekdays = new ArrayList<>();
        List<Time> opens = new ArrayList<>();
        List<Time> closes = new ArrayList<>();
        location.windows().days().forEach((day, windows) -> windows.forEach(window -> {
            weekdays.add(day.getValue());
            opens.add(Time.valueOf(window.opens()));
            closes.add(Time.valueOf(window.closes()));
        }));
        if (weekdays.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO location_time_windows (organization_id, location_id, weekday, opens, closes)
                        SELECT :organizationId, :locationId, w.weekday, w.opens, w.closes
                        FROM unnest(:weekdays::smallint[], :opens::time[], :closes::time[]) AS w(weekday, opens, closes)
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("locationId", location.id())
                .param("weekdays", weekdays.toArray(Integer[]::new))
                .param("opens", opens.stream().map(Time::toString).toArray(String[]::new))
                .param("closes", closes.stream().map(Time::toString).toArray(String[]::new))
                .update();
    }

    private List<CustomerLocation> load(String condition, Map<String, ?> params) {
        List<Row> rows = jdbc.sql("SELECT " + COLUMNS + " FROM customer_locations l " + condition)
                .params(params)
                .query(JdbcLocationRepository::map)
                .list();
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, Map<DayOfWeek, List<TimeWindow>>> windows = new HashMap<>();
        jdbc.sql("""
                        SELECT location_id, weekday, opens, closes FROM location_time_windows
                        WHERE location_id = ANY(:ids) ORDER BY opens
                        """)
                .param("ids", rows.stream().map(Row::id).toArray(UUID[]::new))
                .query(rs -> {
                    windows.computeIfAbsent(rs.getObject("location_id", UUID.class), id -> new EnumMap<>(DayOfWeek.class))
                            .computeIfAbsent(DayOfWeek.of(rs.getInt("weekday")), day -> new ArrayList<>())
                            .add(new TimeWindow(rs.getTime("opens").toLocalTime(), rs.getTime("closes").toLocalTime()));
                });
        return rows.stream()
                .map(row -> row.toLocation(new WeeklyWindows(windows.getOrDefault(row.id(), Map.of()))))
                .toList();
    }

    private static Map<String, Object> parameters(CustomerLocation location) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", location.id());
        params.put("label", location.label());
        params.put("line", location.address().line());
        params.put("neighborhood", location.address().neighborhood());
        params.put("postalCode", location.address().postalCode());
        params.put("city", location.address().city());
        params.put("state", location.address().state());
        params.put("latitude", location.point() == null ? null : location.point().latitude());
        params.put("longitude", location.point() == null ? null : location.point().longitude());
        params.put("status", location.geocodeStatus().name());
        params.put("confidence", location.geocodeConfidence());
        params.put("serviceSeconds", location.serviceSeconds());
        params.put("accessNotes", location.accessNotes());
        params.put("skills", location.requiredSkills().stream().map(Enum::name).sorted().toArray(String[]::new));
        TimeWindow preferred = location.preferences().preferredWindow();
        params.put("preferredDriverId", location.preferences().preferredDriverId());
        params.put("preferredOpens", preferred == null ? null : preferred.opens().toString());
        params.put("preferredCloses", preferred == null ? null : preferred.closes().toString());
        return params;
    }

    private static Row map(ResultSet rs, int row) throws SQLException {
        Double latitude = (Double) rs.getObject("latitude");
        Double longitude = (Double) rs.getObject("longitude");
        Object confidence = rs.getObject("geocode_confidence");
        return new Row(rs.getObject("id", UUID.class), rs.getObject("customer_id", UUID.class), rs.getString("label"),
                new Address(rs.getString("address_line"), rs.getString("neighborhood"), rs.getString("postal_code"),
                        rs.getString("city"), rs.getString("state")),
                latitude == null ? null : new GeoPoint(latitude, longitude),
                GeocodeStatus.valueOf(rs.getString("geocode_status")),
                confidence == null ? null : ((Number) confidence).doubleValue(),
                rs.getInt("service_seconds"), rs.getString("access_notes"),
                Arrays.stream((String[]) rs.getArray("required_skills").getArray())
                        .map(VehicleSkill::valueOf)
                        .collect(Collectors.toSet()),
                new DeliveryPreferences(rs.getObject("preferred_driver_id", UUID.class),
                        rs.getTime("preferred_window_opens") == null ? null
                                : new TimeWindow(rs.getTime("preferred_window_opens").toLocalTime(),
                                        rs.getTime("preferred_window_closes").toLocalTime())));
    }

    private record Row(UUID id, UUID customerId, String label, Address address, GeoPoint point, GeocodeStatus status,
            Double confidence, int serviceSeconds, String accessNotes, java.util.Set<VehicleSkill> skills,
            DeliveryPreferences preferences) {

        CustomerLocation toLocation(WeeklyWindows windows) {
            return new CustomerLocation(id, customerId, label, address, point, status, confidence, serviceSeconds,
                    accessNotes, skills, windows, preferences);
        }
    }
}
