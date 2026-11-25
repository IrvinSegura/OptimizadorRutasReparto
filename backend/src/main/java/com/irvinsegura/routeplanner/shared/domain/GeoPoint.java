package com.irvinsegura.routeplanner.shared.domain;

import java.util.Locale;

/**
 * A point on Earth in WGS 84 (the GPS datum, SRID 4326), as PostGIS and every map provider take it.
 */
public record GeoPoint(double latitude, double longitude) {

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    public GeoPoint {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180) {
            throw new InvalidCoordinatesException();
        }
    }

    /**
     * Great-circle distance, good to a few meters at city scale. Roads are longer: this is a lower bound.
     */
    public double distanceMetersTo(GeoPoint other) {
        double lat1 = Math.toRadians(latitude);
        double lat2 = Math.toRadians(other.latitude);
        double dLat = lat2 - lat1;
        double dLon = Math.toRadians(other.longitude - longitude);
        double a = Math.pow(Math.sin(dLat / 2), 2) + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_METERS * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /**
     * A stable text key rounded to 5 decimals (about 1 m), for caches keyed by place.
     */
    public String key() {
        return String.format(Locale.ROOT, "%.5f,%.5f", latitude, longitude);
    }
}
