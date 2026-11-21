package com.irvinsegura.routeplanner.fleet.domain.model;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * An area the operation is split into for reporting, such as the north or the industrial park. It keeps no vehicle
 * out: results are broken down by the zone each stop falls in.
 *
 * @param color {@code #rrggbb}, to tell zones apart on maps
 * @param area the polygon's corners in order, without repeating the first one at the end
 */
public record DeliveryZone(UUID id, String name, String color, List<GeoPoint> area) {

    /** The colors new zones take in turn when none is chosen. */
    public static final List<String> PALETTE = List.of("#2f6fde", "#1a7f37", "#bf8700", "#8250df", "#cf222e",
            "#0f7b8a", "#bc4c00", "#6e7781");

    private static final Pattern COLOR = Pattern.compile("#[0-9a-f]{6}");

    public DeliveryZone {
        name = Fields.required(name, 80, "zone name");
        color = color == null ? null : color.strip().toLowerCase(Locale.ROOT);
        if (color == null || !COLOR.matcher(color).matches()) {
            throw new InvalidFleetException("Give the zone a color like #2f6fde");
        }
        area = RestrictedZone.corners(area);
    }
}
