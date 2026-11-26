package com.irvinsegura.routeplanner.organizations.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrganizationSettingsTest {

    private static final UUID ORGANIZATION = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-11T16:00:00Z");

    @Test
    void defaultsFitAMexicanDistributor() {
        OrganizationSettings settings = OrganizationSettings.defaultsFor(ORGANIZATION, null, NOW);

        assertThat(settings.timeZone()).isEqualTo(ZoneId.of("America/Mexico_City"));
        assertThat(settings.currency().getCurrencyCode()).isEqualTo("MXN");
        assertThat(settings.capacityDimensions()).containsExactly(CapacityDimension.WEIGHT, CapacityDimension.BOXES);
        assertThat(OrganizationSettings.defaultsFor(ORGANIZATION, "America/Tijuana", NOW).timeZone())
                .isEqualTo(ZoneId.of("America/Tijuana"));
    }

    @Test
    void timeZonesCurrenciesAndLocalesMustBeReal() {
        assertThatThrownBy(() -> OrganizationSettings.zone("Mars/Olympus_Mons"))
                .isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> OrganizationSettings.currency("XYZ")).isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> OrganizationSettings.locale("")).isInstanceOf(InvalidSettingsException.class);
        assertThat(OrganizationSettings.locale("es-MX")).isEqualTo(Locale.forLanguageTag("es-MX"));
    }

    @Test
    void capacityDimensionsAreBetweenOneAndFourWithoutRepeats() {
        assertThatThrownBy(() -> withDimensions(List.of())).isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> withDimensions(List.of(CapacityDimension.WEIGHT, CapacityDimension.WEIGHT)))
                .isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> withDimensions(List.of(CapacityDimension.values())))
                .isInstanceOf(InvalidSettingsException.class);
        assertThat(withDimensions(List.of(CapacityDimension.PALLETS)).capacityDimensions())
                .containsExactly(CapacityDimension.PALLETS);
    }

    @Test
    void operatingRulesStayWithinTheirBounds() {
        assertThatThrownBy(() -> with(-1, 300, 10, 90)).isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> with(800, 49, 10, 90)).isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> with(800, 2001, 10, 90)).isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> with(800, 300, 121, 90)).isInstanceOf(InvalidSettingsException.class);
        assertThatThrownBy(() -> with(800, 300, 10, 6)).isInstanceOf(InvalidSettingsException.class);
        assertThat(with(0, 50, 0, 7).geofenceRadiusMeters()).isEqualTo(50);
    }

    private static OrganizationSettings withDimensions(List<CapacityDimension> dimensions) {
        return new OrganizationSettings(ORGANIZATION, ZoneId.of("America/Mexico_City"), Currency.getInstance("MXN"),
                Locale.forLanguageTag("es-MX"), dimensions, 800, 12_000, 50_000, 300, 10, true, false, true, 90, NOW);
    }

    private static OrganizationSettings with(long costPerKm, int geofence, int tolerance, int retentionDays) {
        return new OrganizationSettings(ORGANIZATION, ZoneId.of("America/Mexico_City"), Currency.getInstance("MXN"),
                Locale.forLanguageTag("es-MX"), List.of(CapacityDimension.WEIGHT), costPerKm, 12_000, 50_000, geofence,
                tolerance, true, false, true, retentionDays, NOW);
    }
}
