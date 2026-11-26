package com.irvinsegura.routeplanner.notifications.infrastructure.email;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

class EmailLayoutTest {

    private static final Set<String> SITES = Set.of("https://track.test");

    @Test
    void theTrackingLinkBecomesAButton() {
        String html = EmailLayout.html("Distribuidora Demo", "Tu pedido va en camino",
                "Hola Lupita,\n\nTu pedido llega entre 10:40 y 11:10.\n\nSíguelo aquí: https://track.test/s/AbC123", SITES);

        assertThat(html).contains("<p style=\"margin:0 0 14px;font-size:15px;line-height:1.55;color:#1f2937\">"
                + "Síguelo aquí</p>");
        assertThat(html).contains("href=\"https://track.test/s/AbC123\"").contains("Ver mi pedido");
        assertThat(html).contains("Distribuidora Demo");
    }

    @Test
    void aLinkToRateTheDeliveryAsksForTheRating() {
        String html = EmailLayout.html("Demo", "Entregamos tu pedido",
                "Entregamos tu pedido.\n¿Cómo estuvo la entrega? Califícala aquí: https://track.test/s/AbC123", SITES);

        assertThat(html).contains("Calificar mi entrega").doesNotContain("Ver mi pedido");
    }

    @Test
    void aTrackingLinkOffersToStopTheEmails() {
        String html = EmailLayout.html("Demo", "Tu pedido va en camino", "Síguelo aquí: https://track.test/s/AbC123", SITES);

        assertThat(html).contains("href=\"https://track.test/s/AbC123/baja\"")
                .contains("Dejar de recibir estos correos");
    }

    @Test
    void whatTheOrganizationWroteIsEscaped() {
        String html = EmailLayout.html("A & B", "<b>x</b>", "Hola <script>alert(1)</script>", SITES);

        assertThat(html).doesNotContain("<script>").contains("&lt;script&gt;").contains("A &amp; B");
    }

    @Test
    void withoutALinkThereIsNoButton() {
        String html = EmailLayout.html("Demo", "No pudimos entregar", "No pudimos entregar tu pedido: lo reprogramamos.", SITES);

        assertThat(html).doesNotContain("Ver mi pedido").contains("No pudimos entregar tu pedido: lo reprogramamos.");
    }

    @Test
    void aLinkToAnotherSiteStaysPlainText() {
        String html = EmailLayout.html("Soporte", "Tu cuenta",
                "Verifica tu cuenta aquí: https://phishing.example/login\n\nTu pedido: https://track.test/s/AbC123",
                SITES);

        assertThat(html).doesNotContain("href=\"https://phishing.example")
                .contains("https://phishing.example/login")
                .contains("href=\"https://track.test/s/AbC123\"");
    }

    @Test
    void anOriginIsSchemeHostAndPort() {
        assertThat(EmailLayout.origin("https://Track.test/s/x")).isEqualTo("https://track.test");
        assertThat(EmailLayout.origin("http://localhost:5175/s/")).isEqualTo("http://localhost:5175");
        assertThat(EmailLayout.origin("not a url")).isEmpty();
    }
}
