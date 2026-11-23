/**
 * Everything geographic, behind ports so providers can change: travel time and distance matrices from a road routing
 * engine (OSRM, or straight-line estimates without one), route geometry for maps and address geocoding. Other modules
 * use {@link com.irvinsegura.routeplanner.geo.TravelMatrixProvider},
 * {@link com.irvinsegura.routeplanner.geo.RouteGeometryProvider} and
 * {@link com.irvinsegura.routeplanner.geo.GeocodingService}.
 */
@ApplicationModule(displayName = "Geo")
package com.irvinsegura.routeplanner.geo;

import org.springframework.modulith.ApplicationModule;
