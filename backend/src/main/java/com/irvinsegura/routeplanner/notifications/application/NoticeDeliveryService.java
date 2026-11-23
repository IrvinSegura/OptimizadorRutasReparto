package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.notifications.domain.model.Messages.EmailMessage;
import com.irvinsegura.routeplanner.notifications.domain.model.Messages.TemplateMessage;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.EmailSender;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.SendFailedException;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.WhatsAppSender;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends the queued notices that are due. Rows are claimed in a short transaction and the providers are called outside
 * it, so a slow provider never holds a database connection; a failure that may pass is tried again later with growing
 * waits, a refusal fails the notice at once. The organization must be bound.
 */
@Service
public class NoticeDeliveryService {

    static final int BATCH = 20;

    private static final Logger log = LoggerFactory.getLogger(NoticeDeliveryService.class);
    // Longer than any send takes: another instance leaves a claimed notice alone until then
    private static final Duration LEASE = Duration.ofMinutes(2);

    private final NotificationRepository notices;
    private final NotificationSettingsRepository settings;
    private final Organizations organizations;
    private final WhatsAppSender whatsapp;
    private final EmailSender email;
    private final DispatchQueries dispatch;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final MeterRegistry meters;

    NoticeDeliveryService(NotificationRepository notices, NotificationSettingsRepository settings,
            Organizations organizations, WhatsAppSender whatsapp, EmailSender email, DispatchQueries dispatch,
            PlatformTransactionManager transactionManager, Clock clock, MeterRegistry meters) {
        this.dispatch = dispatch;
        this.notices = notices;
        this.settings = settings;
        this.organizations = organizations;
        this.whatsapp = whatsapp;
        this.email = email;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.meters = meters;
    }

    private record Senders(Optional<WhatsAppChannel> channel, NotificationSettings settings, String senderName) {
    }

    /**
     * Every organization's due notices, each with its scope bound; one organization's trouble does not stop the rest.
     */
    public void deliverDueEverywhere() {
        for (UUID organizationId : organizations.allIds()) {
            try {
                TenantContext.runAs(organizationId, () -> deliverDue());
            } catch (RuntimeException e) {
                log.warn("Delivering the notices of organization {} failed", organizationId, e);
            }
        }
    }

    /**
     * The bound organization's due notices.
     *
     * @return how many went out
     */
    public int deliverDue() {
        UUID organizationId = TenantContext.requireOrganizationId();
        int sent = 0;
        Senders senders = null;
        while (true) {
            Instant now = clock.instant();
            List<Notice> due = transactions.execute(status -> notices.claimDue(now, now.plus(LEASE), BATCH));
            if (due == null || due.isEmpty()) {
                return sent;
            }
            if (senders == null) {
                senders = transactions.execute(status -> new Senders(settings.whatsappChannel(),
                        settings.settings().orElseGet(NotificationSettings::defaults),
                        organizations.nameOf(organizationId)));
            }
            for (Notice notice : due) {
                sent += deliver(notice, senders) ? 1 : 0;
            }
            if (due.size() < BATCH) {
                return sent;
            }
        }
    }

    private boolean deliver(Notice notice, Senders senders) {
        Optional<String> outdated = outdated(notice);
        if (outdated.isPresent()) {
            transactions.executeWithoutResult(status -> notices.markSkipped(notice.id(), outdated.get(),
                    clock.instant()));
            return false;
        }
        int attempts = notice.attempts() + 1;
        try {
            String providerId = send(notice, senders);
            transactions.executeWithoutResult(status ->
                    notices.markSent(notice.id(), attempts, providerId, clock.instant()));
            count(notice, "sent");
            return true;
        } catch (SendFailedException e) {
            fail(notice, attempts, e.getMessage(), e.retryable());
        } catch (RuntimeException e) {
            log.warn("Sending notice {} failed unexpectedly", notice.id(), e);
            fail(notice, attempts, e.getClass().getSimpleName(), true);
        }
        return false;
    }

    /**
     * Why a notice about the truck coming no longer makes sense: its stop was reached or closed while it waited in
     * the queue. Empty when it still does, and for notices about how a delivery went.
     */
    private Optional<String> outdated(Notice notice) {
        if (notice.kind() != NoticeKind.NEXT_STOP && notice.kind() != NoticeKind.ROUTE_STARTED
                && notice.kind() != NoticeKind.ETA_CHANGED) {
            return Optional.empty();
        }
        Optional<TrackedStop> stop = transactions.execute(status -> dispatch.routeOfStop(notice.stopId())
                .flatMap(route -> route.stops().stream().filter(found -> found.id().equals(notice.stopId()))
                        .findFirst()));
        if (stop == null || stop.isEmpty() || !stop.get().open()) {
            return Optional.of("La entrega ya se cerró");
        }
        if (stop.get().arrivedAt() != null) {
            return Optional.of("El repartidor ya llegó");
        }
        return Optional.empty();
    }

    private String send(Notice notice, Senders senders) {
        if (notice.channel() == NoticeChannel.WHATSAPP) {
            WhatsAppChannel channel = senders.channel().filter(WhatsAppChannel::enabled)
                    .orElseThrow(() -> new SendFailedException("WhatsApp is not connected", false, null));
            return whatsapp.sendTemplate(channel, new TemplateMessage(notice.recipient(), notice.templateName(),
                    notice.templateLanguage(), notice.templateParameters()));
        }
        // The switch is about customers: an address the organization gave for its alerts always gets them
        if (!senders.settings().emailEnabled() && notice.kind() != NoticeKind.DISPATCH_ALERT) {
            throw new SendFailedException("Email notices are turned off", false, null);
        }
        email.send(new EmailMessage(notice.recipient(), senders.settings().replyTo(), senders.senderName(),
                notice.subject(), notice.body()));
        return null;
    }

    private void fail(Notice notice, int attempts, String error, boolean retryable) {
        Instant now = clock.instant();
        String reason = Notice.shortError(error);
        Optional<Instant> retry = retryable ? Notice.retryAfter(attempts, now) : Optional.empty();
        transactions.executeWithoutResult(status -> retry.ifPresentOrElse(
                next -> notices.markRetry(notice.id(), attempts, next, reason, now),
                () -> notices.markFailed(notice.id(), attempts, reason, now)));
        count(notice, retry.isPresent() ? "retry" : "failed");
        if (retry.isEmpty()) {
            log.info("Notice {} ({} {}) failed: {}", notice.id(), notice.kind(), notice.channel(), reason);
        }
    }

    /** {@code routeplanner.notices{channel, outcome}}: what Grafana charts and the failure alert watches. */
    private void count(Notice notice, String outcome) {
        Counter.builder("routeplanner.notices")
                .description("Notice send attempts by channel and outcome")
                .tag("channel", notice.channel().name().toLowerCase(Locale.ROOT))
                .tag("outcome", outcome)
                .register(meters)
                .increment();
    }
}
