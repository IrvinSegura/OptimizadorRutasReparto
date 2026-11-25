package com.irvinsegura.routeplanner.shared.web;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Origins allowed to call the API from a browser.
 *
 * @param allowedOrigins the panel's origins, for the whole API and with the refresh cookie
 * @param driverAppOrigins the installed driver app's origins (the Android app serves its screens from
 *         https://localhost), only for the driver's API and without cookies: the driver app signs in with a bearer
 */
@ConfigurationProperties("routeplanner.web.cors")
public record PanelCorsProperties(List<String> allowedOrigins, List<String> driverAppOrigins) {

    public PanelCorsProperties {
        allowedOrigins = clean(allowedOrigins);
        driverAppOrigins = clean(driverAppOrigins);
    }

    private static List<String> clean(List<String> origins) {
        return origins == null
                ? List.of()
                : origins.stream().map(String::strip).filter(origin -> !origin.isEmpty()).toList();
    }
}
