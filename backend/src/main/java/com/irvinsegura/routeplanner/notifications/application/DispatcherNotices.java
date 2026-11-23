package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTexts;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.Recipients;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationLinks;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes the alerts out of the panel for a dispatcher who is not looking at it: each new alert is queued once for the
 * WhatsApp number and the email address the organization gave for alerts, in Spanish, with a link to the route in
 * Monitoreo. The organization must be bound.
 */
@Service
public class DispatcherNotices {

    private final NotificationRepository notices;
    private final NotificationSettingsRepository settings;
    private final Organizations organizations;
    private final NotificationLinks links;
    private final Clock clock;

    DispatcherNotices(NotificationRepository notices, NotificationSettingsRepository settings,
            Organizations organizations, NotificationLinks links, Clock clock) {
        this.notices = notices;
        this.settings = settings;
        this.organizations = organizations;
        this.links = links;
        this.clock = clock;
    }

    /**
     * @return how many notices were queued; none when the organization gave no number or address for alerts
     */
    @Transactional
    public int queueFor(DispatchAlert alert) {
        NotificationSettings current = settings.settings().orElseGet(NotificationSettings::defaults);
        if (!current.alertsLeaveThePanel()) {
            return 0;
        }
        NoticeTemplate template = settings.templates()
                .getOrDefault(new NoticeTemplate.Key(NoticeKind.DISPATCH_ALERT, NoticeTemplate.DEFAULT_LANGUAGE),
                        NoticeTemplate.defaults(NoticeKind.DISPATCH_ALERT));
        if (!template.enabled()) {
            return 0;
        }
        UUID organizationId = TenantContext.requireOrganizationId();
        // A WhatsApp variable is one line
        Map<String, String> values = Map.of(
                "empresa", organizations.nameOf(organizationId),
                "alerta", NoticeTexts.alert(alert).replaceAll("\\s+", " ").strip(),
                "enlace", links.monitoringUrl(alert.routeId()));
        boolean whatsapp = settings.whatsappChannel().map(WhatsAppChannel::enabled).orElse(false);
        Optional<String> number = whatsapp ? Recipients.whatsappNumber(current.alertWhatsapp()) : Optional.empty();
        Optional<String> email = Recipients.email(current.alertEmail());
        // The notice belongs to the alert's stop, or to its route when it is about the route as a whole
        UUID about = alert.stopId() != null ? alert.stopId() : alert.routeId();
        Instant now = clock.instant();
        int queued = 0;
        if (number.isPresent()) {
            List<String> parameters = NoticeKind.DISPATCH_ALERT.parameters().stream()
                    .map(name -> values.getOrDefault(name, ""))
                    .toList();
            String body = "Plantilla " + template.whatsappTemplate() + ": " + String.join(" · ", parameters);
            queued += notices.queueIfAbsent(Notice.queue(Ids.newId(), about, alert.routeId(), alert.serviceDate(),
                    NoticeKind.DISPATCH_ALERT, NoticeChannel.WHATSAPP, number.get(), null, body,
                    template.whatsappTemplate(), template.whatsappLanguage(), parameters, now), alert.id()) ? 1 : 0;
        }
        if (email.isPresent()) {
            queued += notices.queueIfAbsent(Notice.queue(Ids.newId(), about, alert.routeId(), alert.serviceDate(),
                    NoticeKind.DISPATCH_ALERT, NoticeChannel.EMAIL, email.get(), template.renderSubject(values),
                    template.renderBody(values), null, null, List.of(), now), alert.id()) ? 1 : 0;
        }
        return queued;
    }
}
