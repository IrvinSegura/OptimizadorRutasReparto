package com.irvinsegura.routeplanner.fleet.infrastructure.persistence;

import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Zone polygons to and from the text PostGIS reads and writes. */
final class Polygons {

    private Polygons() {
    }

    /** A closed ring in longitude-latitude order, as WKT wants it. */
    static String wkt(List<GeoPoint> area) {
        List<GeoPoint> ring = new ArrayList<>(area);
        ring.add(area.getFirst());
        return "SRID=4326;POLYGON((" + ring.stream()
                .map(point -> String.format(Locale.ROOT, "%.7f %.7f", point.longitude(), point.latitude()))
                .collect(Collectors.joining(", ")) + "))";
    }

    /** Reads {@code POLYGON((lng lat,lng lat,...))}, the outer ring only. */
    static List<GeoPoint> parse(String text) {
        int start = text.indexOf("((") + 2;
        int end = text.indexOf(')', start);
        return Arrays.stream(text.substring(start, end).split(","))
                .map(String::strip)
                .map(pair -> pair.split("\s+"))
                .map(xy -> new GeoPoint(Double.parseDouble(xy[1]), Double.parseDouble(xy[0])))
                .toList();
    }
}
