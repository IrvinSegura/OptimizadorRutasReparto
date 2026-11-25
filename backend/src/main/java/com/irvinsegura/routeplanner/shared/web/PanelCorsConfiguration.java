package com.irvinsegura.routeplanner.shared.web;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Used by Spring Security's CORS support: the panel's origins may call the API from a browser, and the installed
 * driver app only the driver's part of it.
 */
@Configuration(proxyBeanMethods = false)
class PanelCorsConfiguration {

    private static final List<String> METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final List<String> EXPOSED = List.of(HttpHeaders.LOCATION, HttpHeaders.RETRY_AFTER,
            CorrelationIdFilter.HEADER);

    @Bean
    CorsConfigurationSource corsConfigurationSource(PanelCorsProperties origins) {
        CorsConfiguration panel = new CorsConfiguration();
        panel.setAllowedOrigins(origins.allowedOrigins());
        panel.setAllowedMethods(METHODS);
        panel.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, CorrelationIdFilter.HEADER,
                "X-CSRF-Protection", "Idempotency-Key"));
        panel.setExposedHeaders(EXPOSED);
        // The refresh token travels in an HttpOnly cookie
        panel.setAllowCredentials(true);
        panel.setMaxAge(Duration.ofMinutes(10));

        // The driver app sends its bearer in a header and has no cookie to protect; the panel may call these too
        CorsConfiguration driver = new CorsConfiguration();
        driver.setAllowedOrigins(Stream.concat(origins.allowedOrigins().stream(),
                origins.driverAppOrigins().stream()).distinct().toList());
        driver.setAllowedMethods(METHODS);
        driver.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE, HttpHeaders.ACCEPT,
                CorrelationIdFilter.HEADER));
        driver.setExposedHeaders(EXPOSED);
        driver.setAllowCredentials(false);
        driver.setMaxAge(Duration.ofMinutes(10));

        // The first pattern that matches wins, so the driver's paths go before the rest of the API
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/v1/driver/**", driver);
        source.registerCorsConfiguration("/api/v1/auth/driver/**", driver);
        source.registerCorsConfiguration("/api/**", panel);
        return source;
    }
}
