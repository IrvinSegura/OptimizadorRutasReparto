package com.irvinsegura.routeplanner.shared.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

class PanelCorsConfigurationTest {

    private static final String PANEL = "https://panel.example.com";
    private static final String DRIVER_APP = "https://localhost";

    private final CorsConfigurationSource source = new PanelCorsConfiguration()
            .corsConfigurationSource(new PanelCorsProperties(List.of(PANEL), List.of(DRIVER_APP)));

    @Test
    void theInstalledDriverAppReachesOnlyTheDriversApiAndWithoutCookies() {
        CorsConfiguration route = configurationFor("/api/v1/driver/routes/today");
        CorsConfiguration activation = configurationFor("/api/v1/auth/driver/activation");

        assertThat(route.checkOrigin(DRIVER_APP)).isEqualTo(DRIVER_APP);
        assertThat(activation.checkOrigin(DRIVER_APP)).isEqualTo(DRIVER_APP);
        assertThat(route.getAllowCredentials()).isFalse();
        // The rest of the API, and the panel's sign-in with its cookie, stay closed to it
        assertThat(configurationFor("/api/v1/orders").checkOrigin(DRIVER_APP)).isNull();
        assertThat(configurationFor("/api/v1/auth/refresh").checkOrigin(DRIVER_APP)).isNull();
    }

    @Test
    void thePanelKeepsTheWholeApiWithItsCookie() {
        CorsConfiguration orders = configurationFor("/api/v1/orders");

        assertThat(orders.checkOrigin(PANEL)).isEqualTo(PANEL);
        assertThat(orders.getAllowCredentials()).isTrue();
        assertThat(configurationFor("/api/v1/driver/routes/today").checkOrigin(PANEL)).isEqualTo(PANEL);
        assertThat(configurationFor("/api/v1/orders").checkOrigin("https://evil.example.com")).isNull();
    }

    private CorsConfiguration configurationFor(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", path);
        request.setRequestURI(path);
        return source.getCorsConfiguration(request);
    }
}
