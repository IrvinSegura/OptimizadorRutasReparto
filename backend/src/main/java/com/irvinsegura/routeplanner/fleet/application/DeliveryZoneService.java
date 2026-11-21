package com.irvinsegura.routeplanner.fleet.application;

import com.irvinsegura.routeplanner.fleet.application.ZoneService.Corner;
import com.irvinsegura.routeplanner.fleet.domain.model.DeliveryZone;
import com.irvinsegura.routeplanner.fleet.domain.model.FleetItemNotFoundException;
import com.irvinsegura.routeplanner.fleet.domain.model.InvalidFleetException;
import com.irvinsegura.routeplanner.fleet.domain.port.DeliveryZoneRepository;
import com.irvinsegura.routeplanner.fleet.domain.port.ZoneRepository;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The areas the operation is split into for reporting. Results by zone use the zones as they are now, so redrawing
 * one changes past periods too.
 */
@Service
public class DeliveryZoneService {

    private final DeliveryZoneRepository zones;
    private final ZoneRepository shapes;
    private final Clock clock;

    DeliveryZoneService(DeliveryZoneRepository zones, ZoneRepository shapes, Clock clock) {
        this.zones = zones;
        this.shapes = shapes;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<DeliveryZoneView> zones() {
        return zones.all().stream().map(DeliveryZoneView::of).toList();
    }

    /** Without a color, the zone takes the next one of the palette. */
    @Transactional
    public DeliveryZoneView create(DeliveryZoneCommand command) {
        String color = command.color() != null ? command.color()
                : DeliveryZone.PALETTE.get(zones.countEver() % DeliveryZone.PALETTE.size());
        DeliveryZone zone = checked(command.toZone(Ids.newId(), color));
        zones.insert(zone);
        return DeliveryZoneView.of(zone);
    }

    @Transactional
    public DeliveryZoneView update(UUID id, DeliveryZoneCommand command) {
        DeliveryZone current = own(id);
        DeliveryZone zone = checked(command.toZone(id, command.color() != null ? command.color() : current.color()));
        zones.update(zone);
        return DeliveryZoneView.of(zone);
    }

    @Transactional
    public void archive(UUID id) {
        own(id);
        zones.archive(id, clock.instant());
    }

    private DeliveryZone checked(DeliveryZone zone) {
        if (!shapes.isSimpleShape(zone.area())) {
            throw new InvalidFleetException("The zone's edges cross each other; draw it again without crossings");
        }
        return zone;
    }

    private DeliveryZone own(UUID id) {
        return zones.find(id).orElseThrow(() -> new FleetItemNotFoundException("ZONE"));
    }

    /**
     * @param color {@code #rrggbb}; null keeps the current one, or picks one for a new zone
     */
    public record DeliveryZoneCommand(String name, String color, List<Corner> area) {

        DeliveryZone toZone(UUID id, String color) {
            List<GeoPoint> corners = area == null ? List.of()
                    : area.stream().map(corner -> new GeoPoint(corner.latitude(), corner.longitude())).toList();
            return new DeliveryZone(id, name, color, corners);
        }
    }

    public record DeliveryZoneView(UUID id, String name, String color, List<Corner> area) {

        static DeliveryZoneView of(DeliveryZone zone) {
            return new DeliveryZoneView(zone.id(), zone.name(), zone.color(),
                    zone.area().stream().map(point -> new Corner(point.latitude(), point.longitude())).toList());
        }
    }
}
