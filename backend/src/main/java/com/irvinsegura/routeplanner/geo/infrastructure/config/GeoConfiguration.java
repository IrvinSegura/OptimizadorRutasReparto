package com.irvinsegura.routeplanner.geo.infrastructure.config;

import com.irvinsegura.routeplanner.geo.domain.port.Geocoder;
import com.irvinsegura.routeplanner.geo.domain.port.RoutingEngine;
import com.irvinsegura.routeplanner.geo.infrastructure.geocoding.Geocoders;
import com.irvinsegura.routeplanner.geo.infrastructure.routing.RoutingEngines;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Picks the routing engine and geocoder from {@link GeoProperties}.
 */
@Configuration(proxyBeanMethods = false)
class GeoConfiguration {

    @Bean
    RoutingEngine routingEngine(GeoProperties properties) {
        return RoutingEngines.create(properties.routing());
    }

    @Bean
    Geocoder geocoder(GeoProperties properties) {
        return Geocoders.create(properties.geocoding());
    }
}
