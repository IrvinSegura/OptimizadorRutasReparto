package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the notifications module answers with.
 */
public final class NotificationViews {

    private NotificationViews() {
    }

    /**
     * @param whatsapp null until a number is connected
     * @param variables what an email may say in braces
     * @param templates every kind in every language
     * @param alertWhatsapp where alerts go by WhatsApp besides the panel; {@code alertEmail}, by email
     */
    public record SettingsView(boolean emailEnabled, String replyTo, String alertWhatsapp, String alertEmail,
            List<TemplateView> templates, WhatsAppView whatsapp, List<String> variables, List<String> languages) {
    }

    /**
     * @param parameters what the approved WhatsApp template's {{1}}, {{2}}… receive, in order
     * @param customized false while the kind uses the defaults
     */
    public record TemplateView(NoticeKind kind, String language, boolean enabled, String whatsappTemplate,
            String whatsappLanguage, String emailSubject, String emailBody, List<String> parameters,
            boolean customized) {

        static TemplateView of(NoticeTemplate template, boolean customized) {
            return new TemplateView(template.kind(), template.language(), template.enabled(),
                    template.whatsappTemplate(),
                    template.whatsappLanguage(), template.emailSubject(), template.emailBody(),
                    template.kind().parameters(), customized);
        }
    }

    /**
     * Never the secrets: only whether they are saved.
     *
     * @param webhookUrl and verifyToken go into Meta's webhook settings
     */
    public record WhatsAppView(String phoneNumberId, String displayPhoneNumber, boolean enabled, String webhookUrl,
            String verifyToken, Instant updatedAt) {
    }

    /**
     * @param customerName null if the stop was cancelled since
     * @param recipient masked: enough to recognize it
     * @param subject email only
     * @param body what the customer read; for WhatsApp, a summary of the template and its values
     * @param templateName WhatsApp only
     * @param templateValues WhatsApp only: each template variable with the value it carried, in the template's order
     */
    public record NoticeView(UUID id, UUID stopId, UUID routeId, LocalDate serviceDate, String customerName,
            NoticeKind kind, String channel, String recipient, String status, int attempts, String lastError,
            Instant createdAt, Instant sentAt, String subject, String body, String templateName,
            Map<String, String> templateValues) {
    }

    /**
     * @param customerName null if the stop was cancelled since
     */
    public record RatingView(UUID stopId, UUID routeId, LocalDate serviceDate, String customerName, int score,
            String comment, Instant createdAt) {
    }

    public record StopNotices(List<NoticeView> notices, RatingView rating) {
    }

    /**
     * @param requestId CUSTOMER_REQUEST only: the request to answer
     * @param reply what the office answered the customer, once it did
     * @param resolvedAt when it closed by itself because it stopped mattering (the stop closed, the route ended)
     */
    public record AlertView(UUID id, LocalDate serviceDate, UUID routeId, UUID stopId, DispatchAlert.Kind kind,
            String vehicleName, String customerName, Integer minutesLate, Integer distanceMeters, String reason,
            String detail, Instant createdAt, Instant acknowledgedAt, Instant resolvedAt, UUID requestId, String reply,
            Instant repliedAt) {

        static AlertView of(DispatchAlert alert, CustomerRequest request) {
            return new AlertView(alert.id(), alert.serviceDate(), alert.routeId(), alert.stopId(), alert.kind(),
                    alert.vehicleName(), alert.customerName(), alert.minutesLate(), alert.distanceMeters(),
                    alert.reason(), alert.detail(), alert.createdAt(), alert.acknowledgedAt(), alert.resolvedAt(),
                    alert.requestId(),
                    request == null ? null : request.reply(), request == null ? null : request.repliedAt());
        }
    }

    /**
     * One store report of the office's inbox.
     *
     * @param vehicleName the truck of the route; null if the request raised no alert
     * @param alertId the request's alert in Monitoring; null if it raised none
     * @param seenAt when someone marked the alert as seen, or answered
     * @param pending nobody answered yet: marking the alert as seen does not settle it, the store still waits
     */
    public record CustomerRequestView(UUID id, UUID stopId, UUID routeId, LocalDate serviceDate, String customerName,
            String vehicleName, CustomerRequest.Kind kind, String message, LocalDate preferredDate, Instant createdAt,
            String reply, Instant repliedAt, UUID alertId, Instant seenAt, boolean pending) {

        static CustomerRequestView of(CustomerRequest request, DispatchAlert alert) {
            Instant seenAt = alert == null ? null : alert.acknowledgedAt();
            return new CustomerRequestView(request.id(), request.stopId(), request.routeId(), request.serviceDate(),
                    request.customerName(), alert == null ? null : alert.vehicleName(), request.kind(),
                    request.message(), request.preferredDate(), request.createdAt(), request.reply(),
                    request.repliedAt(), alert == null ? null : alert.id(), seenAt,
                    !request.replied());
        }
    }

    /**
     * @param channels where the answer was queued (WHATSAPP, EMAIL); empty when the customer has neither, so the
     *     office should call them
     */
    public record ReplyView(UUID requestId, String reply, Instant repliedAt, List<String> channels) {
    }
}
