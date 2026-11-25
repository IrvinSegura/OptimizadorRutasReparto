package com.irvinsegura.routeplanner.geo.infrastructure.geocoding;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.geo.domain.port.Geocoder.Address;
import com.irvinsegura.routeplanner.geo.infrastructure.geocoding.NominatimGeocoder.Parts;
import org.junit.jupiter.api.Test;

class NominatimGeocoderTest {

    @Test
    void writesTheStreetAndNumberTheMexicanWay() {
        Address address = NominatimGeocoder.address(new Parts("121", "Avenida Juárez", null, null, null, "Centro",
                null, null, null, "Monterrey", null, null, null, "Nuevo León", "64000"), "121, Avenida Juárez, Centro, Monterrey");

        assertThat(address.line()).isEqualTo("Avenida Juárez 121");
        assertThat(address.neighborhood()).isEqualTo("Centro");
        assertThat(address.city()).isEqualTo("Monterrey");
        assertThat(address.postalCode()).isEqualTo("64000");
        assertThat(address.state()).isEqualTo("Nuevo León");
    }

    @Test
    void fallsBackToWhateverNamesThePlace() {
        Address address = NominatimGeocoder.address(new Parts(null, null, "Paseo Santa Lucía", null, null, null,
                "Barrio Antiguo", null, null, null, null, null, "Apodaca", "Nuevo León", null), "Paseo Santa Lucía, Apodaca");

        assertThat(address.line()).isEqualTo("Paseo Santa Lucía");
        assertThat(address.neighborhood()).isEqualTo("Barrio Antiguo");
        assertThat(address.city()).isEqualTo("Apodaca");
    }

    @Test
    void findsTheColoniaWhereMexicanAddressesKeepIt() {
        Address address = NominatimGeocoder.address(new Parts(null, "Calle General Juan Zuazua", null, null, null,
                null, null, "Centro", null, "Monterrey", null, null, null, "Nuevo León", "67000"), "Centro");

        assertThat(address.neighborhood()).isEqualTo("Centro");
    }
}
