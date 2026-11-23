package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * How the bound organization talks to its customers.
 */
public interface NotificationSettingsRepository {

    /**
     * The templates the organization changed, by kind and language; the others use {@link NoticeTemplate#defaults}.
     */
    Map<NoticeTemplate.Key, NoticeTemplate> templates();

    void saveTemplate(NoticeTemplate template, Instant now);

    Optional<NotificationSettings> settings();

    void saveSettings(NotificationSettings settings, Instant now);

    Optional<WhatsAppChannel> whatsappChannel();

    /**
     * Saves the channel and its webhook key, secrets encrypted.
     */
    void saveWhatsAppChannel(WhatsAppChannel channel);

    void deleteWhatsAppChannel();

    /**
     * The organization a webhook key belongs to. Works with no organization bound: the webhook says only its key.
     */
    Optional<UUID> organizationOfChannelKey(String channelKey);
}
