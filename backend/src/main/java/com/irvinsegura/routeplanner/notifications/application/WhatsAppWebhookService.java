package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.notifications.domain.model.NoticeStatus;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.WebhookRejectedException;
import com.irvinsegura.routeplanner.notifications.domain.model.WebhookSignature;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Meta's webhook for a connected number: the subscription check, then status reports (sent, delivered, read, failed)
 * of the notices sent. Incoming customer messages are ignored; this platform does not chat. Public: no organization is
 * bound until the key in the URL names one.
 */
@Service
public class WhatsAppWebhookService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);

    private final NotificationSettingsRepository settings;
    private final NotificationRepository notices;
    private final TransactionTemplate transactions;
    private final JsonMapper json;
    private final Clock clock;

    WhatsAppWebhookService(NotificationSettingsRepository settings, NotificationRepository notices,
            PlatformTransactionManager transactionManager, JsonMapper json, Clock clock) {
        this.settings = settings;
        this.notices = notices;
        this.transactions = new TransactionTemplate(transactionManager);
        this.json = json;
        this.clock = clock;
    }

    /**
     * @return the challenge, which Meta expects back as is
     * @throws WebhookRejectedException unless the verify token is the channel's
     */
    public String verifySubscription(String channelKey, String mode, String verifyToken, String challenge) {
        WhatsAppChannel channel = channel(channelKey);
        boolean matches = verifyToken != null && MessageDigest.isEqual(
                channel.verifyToken().getBytes(StandardCharsets.UTF_8), verifyToken.getBytes(StandardCharsets.UTF_8));
        if (!"subscribe".equals(mode) || !matches || challenge == null) {
            throw new WebhookRejectedException();
        }
        return challenge;
    }

    /**
     * @throws WebhookRejectedException unless the body carries the channel's app secret signature
     */
    public void receive(String channelKey, byte[] body, String signature) {
        WhatsAppChannel channel = channel(channelKey);
        if (!WebhookSignature.matches(channel.appSecret(), body, signature)) {
            throw new WebhookRejectedException();
        }
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (JacksonException e) {
            // Signed by Meta yet unreadable: nothing to do, and answering an error would only make Meta resend it
            log.warn("Ignored an unreadable WhatsApp webhook delivery");
            return;
        }
        TenantContext.runAs(channel.organizationId(), () -> transactions.executeWithoutResult(status -> {
            for (JsonNode entry : root.path("entry")) {
                for (JsonNode change : entry.path("changes")) {
                    JsonNode value = change.path("value");
                    if (!channel.receivesFor(value.path("metadata").path("phone_number_id").asString(""))) {
                        continue;
                    }
                    for (JsonNode report : value.path("statuses")) {
                        report(report);
                    }
                }
            }
        }));
    }

    private void report(JsonNode report) {
        String messageId = report.path("id").asString("");
        Optional<NoticeStatus> status = switch (report.path("status").asString("")) {
            case "sent" -> Optional.of(NoticeStatus.SENT);
            case "delivered" -> Optional.of(NoticeStatus.DELIVERED);
            case "read" -> Optional.of(NoticeStatus.READ);
            case "failed" -> Optional.of(NoticeStatus.FAILED);
            default -> Optional.empty();
        };
        if (messageId.isEmpty() || status.isEmpty()) {
            return;
        }
        String error = null;
        if (status.get() == NoticeStatus.FAILED) {
            JsonNode first = report.path("errors").path(0);
            error = "WhatsApp " + first.path("code").asString("?") + ": "
                    + first.path("title").asString(first.path("message").asString("failed"));
        }
        notices.reportStatus(messageId, status.get(), error, clock.instant());
    }

    private WhatsAppChannel channel(String channelKey) {
        UUID organizationId = settings.organizationOfChannelKey(channelKey).orElseThrow(WebhookRejectedException::new);
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> settings.whatsappChannel()))
                .orElseThrow(WebhookRejectedException::new);
    }
}
