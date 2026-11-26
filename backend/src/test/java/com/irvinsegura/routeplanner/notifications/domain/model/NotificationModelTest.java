package com.irvinsegura.routeplanner.notifications.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidTemplateException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationModelTest {

    private static final ZoneId MEXICO = ZoneId.of("America/Mexico_City");

    @Test
    void phonesAreWrittenAsWhatsAppTakesThem() {
        assertThat(Recipients.whatsappNumber("81 1234 5678")).contains("528112345678");
        assertThat(Recipients.whatsappNumber("(81) 1234-5678")).contains("528112345678");
        assertThat(Recipients.whatsappNumber("+52 1 81 1234 5678")).contains("5218112345678");
        assertThat(Recipients.whatsappNumber("0014155550100")).contains("14155550100");
        assertThat(Recipients.whatsappNumber("1234")).isEmpty();
        assertThat(Recipients.whatsappNumber("ext. 12")).isEmpty();
        assertThat(Recipients.whatsappNumber(null)).isEmpty();
    }

    @Test
    void recipientsAreMaskedForThePanel() {
        assertThat(Recipients.masked(NoticeChannel.WHATSAPP, "528112345678")).isEqualTo("+********5678");
        assertThat(Recipients.masked(NoticeChannel.EMAIL, "tienda@example.com")).isEqualTo("t***@example.com");
        assertThat(Recipients.email("no es correo")).isEmpty();
        assertThat(Recipients.email(" ventas@tienda.mx ")).contains("ventas@tienda.mx");
    }

    @Test
    void timesReadOnFiveMinuteMarks() {
        Instant estimate = LocalDate.of(2026, 11, 11).atTime(10, 52).atZone(MEXICO).toInstant();
        assertThat(NoticeTexts.range(estimate, MEXICO)).isEqualTo("10:35 y 11:10");
        assertThat(NoticeTexts.around(estimate, MEXICO)).isEqualTo("10:50");
        assertThat(NoticeTexts.around(estimate.plusSeconds(60), MEXICO)).isEqualTo("10:55");
        assertThat(NoticeTexts.failureReason("NO_SUCH_REASON")).isEqualTo("un imprevisto en la ruta");
        assertThat(NoticeTexts.orders(List.of(), "Abarrotes")).isEqualTo("de Abarrotes");
        assertThat(NoticeTexts.firstName("  Juan Pérez ")).isEqualTo("Juan");
    }

    @Test
    void emailsFillTheirVariables() {
        NoticeTemplate template = NoticeTemplate.defaults(NoticeKind.ROUTE_STARTED);
        Map<String, String> values = Map.of("cliente", "Tienda 1", "empresa", "Abarrotes", "hora", "10:40 y 11:10",
                "enlace", "https://example.com/s/abc");
        assertThat(template.renderSubject(values)).isEqualTo("Tu pedido de Abarrotes llega hoy");
        assertThat(template.renderBody(values)).contains("Hola Tienda 1:").contains("entre las 10:40 y 11:10")
                .contains("https://example.com/s/abc");
        // A replacement with $ or \ is taken literally
        assertThat(template.renderBody(Map.of("cliente", "$1 \\ Tienda"))).contains("Hola $1 \\ Tienda:");
    }

    @Test
    void templatesRefuseWhatWhatsAppOrTheEmailCannotUse() {
        assertThatThrownBy(() -> new NoticeTemplate(NoticeKind.DELIVERED, true, "Entrega Realizada", "es_MX", "a",
                "b")).isInstanceOf(InvalidTemplateException.class);
        assertThatThrownBy(() -> new NoticeTemplate(NoticeKind.DELIVERED, true, "entrega", "spanish", "a", "b"))
                .isInstanceOf(InvalidTemplateException.class);
        assertThatThrownBy(() -> new NoticeTemplate(NoticeKind.DELIVERED, true, "entrega", "es", "a",
                "Hola {nombre}")).isInstanceOf(InvalidTemplateException.class);
        for (NoticeKind kind : NoticeKind.values()) {
            assertThat(NoticeTemplate.defaults(kind).kind()).isEqualTo(kind);
        }
    }

    @Test
    void retriesWaitLongerEachTimeThenStop() {
        Instant now = Instant.parse("2026-11-11T16:00:00Z");
        assertThat(Notice.retryAfter(1, now)).contains(now.plusSeconds(30));
        assertThat(Notice.retryAfter(5, now)).contains(now.plusSeconds(3600));
        assertThat(Notice.retryAfter(6, now)).isEmpty();
        assertThat(Notice.shortError("x".repeat(900))).hasSize(Notice.MAX_ERROR);
    }

    @Test
    void linksWorkUntilDaysAfterTheDelivery() {
        Instant expiry = TrackingLink.expiryFor(LocalDate.of(2026, 11, 11), MEXICO);
        assertThat(expiry).isEqualTo(LocalDate.of(2026, 12, 12).atStartOfDay(MEXICO).toInstant());
    }

    @Test
    void webhookSignaturesAreChecked() {
        byte[] body = "{\"entry\":[]}".getBytes(StandardCharsets.UTF_8);
        String signature = WebhookSignature.sign("secret", body);
        assertThat(WebhookSignature.matches("secret", body, signature)).isTrue();
        assertThat(WebhookSignature.matches("other", body, signature)).isFalse();
        assertThat(WebhookSignature.matches("secret", body, "sha256=zz")).isFalse();
        assertThat(WebhookSignature.matches("secret", body, null)).isFalse();
    }
}
