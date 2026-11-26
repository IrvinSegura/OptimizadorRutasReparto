package com.irvinsegura.routeplanner.notifications.infrastructure.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.notifications.domain.model.Messages.TemplateMessage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GraphWhatsAppSenderTest {

    @Test
    void mexicanMobilesAreSentToWithoutTheOldOne() {
        assertThat(GraphWhatsAppSender.recipient("5218112345678")).isEqualTo("528112345678");
        assertThat(GraphWhatsAppSender.recipient("528112345678")).isEqualTo("528112345678");
        assertThat(GraphWhatsAppSender.recipient("14155550100")).isEqualTo("14155550100");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aTemplateCarriesItsLanguageAndBodyVariables() {
        Map<String, Object> body = GraphWhatsAppSender.body(new TemplateMessage("5218112345678", "ruta_iniciada",
                "es_MX", List.of("Tienda 1", "Abarrotes\nLa Esperanza", "")));

        assertThat(body).containsEntry("type", "template").containsEntry("to", "528112345678");
        Map<?, ?> template = (Map<?, ?>) body.get("template");
        assertThat(template.get("name")).isEqualTo("ruta_iniciada");
        assertThat(template.get("language")).isEqualTo(Map.of("code", "es_MX"));
        List<Object> parameters = (List<Object>) ((Map<?, ?>) ((List<?>) template.get("components")).getFirst())
                .get("parameters");
        assertThat(parameters).containsExactly(
                Map.of("type", "text", "text", "Tienda 1"),
                // Meta refuses line breaks and empty values in a variable
                Map.of("type", "text", "text", "Abarrotes La Esperanza"),
                Map.of("type", "text", "text", "-"));
    }
}
