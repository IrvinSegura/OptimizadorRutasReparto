package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.notifications.application.NotificationViews.SettingsView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.TemplateView;
import com.irvinsegura.routeplanner.notifications.application.NotificationViews.WhatsAppView;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.WhatsAppChannelNotFoundException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationLinks;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What customers are told and through which channels. The organization must be bound.
 */
@Service
public class NotificationSettingsService {

    private final NotificationSettingsRepository settings;
    private final NotificationLinks links;
    private final Clock clock;

    NotificationSettingsService(NotificationSettingsRepository settings, NotificationLinks links, Clock clock) {
        this.settings = settings;
        this.links = links;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public SettingsView view() {
        NotificationSettings current = settings.settings().orElseGet(NotificationSettings::defaults);
        Map<NoticeTemplate.Key, NoticeTemplate> saved = settings.templates();
        List<TemplateView> templates = NoticeTemplate.LANGUAGES.stream()
                .flatMap(language -> Arrays.stream(NoticeKind.values()).map(kind -> {
                    NoticeTemplate own = saved.get(new NoticeTemplate.Key(kind, language));
                    return own != null ? TemplateView.of(own, true)
                            : TemplateView.of(NoticeTemplate.defaults(kind, language), false);
                }))
                .toList();
        WhatsAppView whatsapp = settings.whatsappChannel().map(this::view).orElse(null);
        return new SettingsView(current.emailEnabled(), current.replyTo(), current.alertWhatsapp(),
                current.alertEmail(), templates, whatsapp, NoticeTemplate.VARIABLES, NoticeTemplate.LANGUAGES);
    }

    @Transactional
    public SettingsView change(NotificationSettings newSettings, List<NoticeTemplate> templates) {
        settings.saveSettings(newSettings, clock.instant());
        templates.forEach(template -> settings.saveTemplate(template, clock.instant()));
        return view();
    }

    /**
     * Connects a number, or changes the connected one. Blank secrets keep the saved ones.
     */
    @Transactional
    public WhatsAppView connectWhatsApp(WhatsAppChannel.Settings channelSettings) {
        WhatsAppChannel channel = settings.whatsappChannel()
                .map(existing -> {
                    existing.change(channelSettings, clock.instant());
                    return existing;
                })
                .orElseGet(() -> WhatsAppChannel.connect(TenantContext.requireOrganizationId(),
                        SecretTokens.generate(), SecretTokens.generate(), channelSettings, clock.instant()));
        settings.saveWhatsAppChannel(channel);
        return view(channel);
    }

    @Transactional
    public void disconnectWhatsApp() {
        if (settings.whatsappChannel().isEmpty()) {
            throw new WhatsAppChannelNotFoundException();
        }
        settings.deleteWhatsAppChannel();
    }

    private WhatsAppView view(WhatsAppChannel channel) {
        return new WhatsAppView(channel.phoneNumberId(), channel.displayPhoneNumber(), channel.enabled(),
                links.whatsappWebhookUrl(channel.channelKey()), channel.verifyToken(), channel.updatedAt());
    }
}
