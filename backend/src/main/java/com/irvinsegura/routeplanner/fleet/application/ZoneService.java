package com.irvinsegura.routeplanner.fleet.application;

import com.irvinsegura.routeplanner.fleet.domain.model.FleetItemNotFoundException;
import com.irvinsegura.routeplanner.fleet.domain.model.InvalidFleetException;
import com.irvinsegura.routeplanner.fleet.domain.model.RestrictedZone;
import com.irvinsegura.routeplanner.fleet.domain.model.VehicleType;
import com.irvinsegura.routeplanner.fleet.domain.port.ZoneRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import java.time.Clock;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The areas some vehicle types may not drive into. Plans made from now on keep their trucks out; published plans
 * stay as they were.
 */
@Service
public class ZoneService {

    private final ZoneRepository zones;
    private final Clock clock;

    ZoneService(ZoneRepository zones, Clock clock) {
        this.zones = zones;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ZoneView> zones() {
        return zones.all().stream().map(ZoneView::of).toList();
    }

    @Transactional
    public ZoneView create(ZoneCommand command) {
        RestrictedZone zone = checked(command.toZone(Ids.newId()));
        zones.insert(zone);
        return ZoneView.of(zone);
    }

    @Transactional
    public ZoneView update(UUID id, ZoneCommand command) {
        own(id);
        RestrictedZone zone = checked(command.toZone(id));
        zones.update(zone);
        return ZoneView.of(zone);
    }

    @Transactional
    public void archive(UUID id) {
        own(id);
        zones.archive(id, clock.instant());
    }

    private RestrictedZone checked(RestrictedZone zone) {
        if (!zones.isSimpleShape(zone.area())) {
            throw new InvalidFleetException("The zone's edges cross each other; draw it again without crossings");
        }
        return zone;
    }

    private RestrictedZone own(UUID id) {
        return zones.find(id).orElseThrow(() -> new FleetItemNotFoundException("ZONE"));
    }

    public record Corner(double latitude, double longitude) {
    }

    /**
     * @param restrictedFrom with {@code restrictedTo}, the hours it holds; both null for the whole day
     */
    public record ZoneCommand(String name, List<Corner> area, Set<VehicleType> blockedTypes, LocalTime restrictedFrom,
            LocalTime restrictedTo) {

        RestrictedZone toZone(UUID id) {
            List<GeoPoint> corners = area == null ? List.of()
                    : area.stream().map(corner -> new GeoPoint(corner.latitude(), corner.longitude())).toList();
            return new RestrictedZone(id, name, corners, blockedTypes, restrictedFrom, restrictedTo);
        }
    }

    public record ZoneView(UUID id, String name, List<Corner> area, Set<VehicleType> blockedTypes,
            LocalTime restrictedFrom, LocalTime restrictedTo) {

        static ZoneView of(RestrictedZone zone) {
            return new ZoneView(zone.id(), zone.name(),
                    zone.area().stream().map(point -> new Corner(point.latitude(), point.longitude())).toList(),
                    new TreeSet<>(zone.blockedTypes()), zone.restrictedFrom(), zone.restrictedTo());
        }
    }
}
