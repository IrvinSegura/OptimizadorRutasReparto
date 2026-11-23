package com.irvinsegura.routeplanner.notifications.infrastructure.persistence;

import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.instant;
import static com.irvinsegura.routeplanner.notifications.infrastructure.persistence.JdbcNotificationRepository.timestamp;

import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.shared.crypto.SecretCipher;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcNotificationSettingsRepository implements NotificationSettingsRepository {

    private final JdbcClient jdbc;
    private final SecretCipher cipher;

    JdbcNotificationSettingsRepository(JdbcClient jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public Map<NoticeTemplate.Key, NoticeTemplate> templates() {
        Map<NoticeTemplate.Key, NoticeTemplate> templates = new HashMap<>();
        jdbc.sql("""
                        SELECT kind, language, enabled, whatsapp_template, whatsapp_language, email_subject,
                            email_body
                        FROM notification_templates
                        """)
                .query((rs, row) -> new NoticeTemplate(NoticeKind.valueOf(rs.getString("kind")),
                        rs.getString("language"), rs.getBoolean("enabled"), rs.getString("whatsapp_template"),
                        rs.getString("whatsapp_language"), rs.getString("email_subject"), rs.getString("email_body")))
                .list()
                .forEach(template -> templates.put(template.key(), template));
        return templates;
    }

    @Override
    public void saveTemplate(NoticeTemplate template, Instant now) {
        jdbc.sql("""
                        INSERT INTO notification_templates (organization_id, kind, language, enabled,
                            whatsapp_template, whatsapp_language, email_subject, email_body, updated_at)
                        VALUES (:organizationId, :kind, :language, :enabled, :whatsappTemplate, :whatsappLanguage,
                            :subject, :body, :now)
                        ON CONFLICT (organization_id, kind, language) DO UPDATE SET enabled = excluded.enabled,
                            whatsapp_template = excluded.whatsapp_template,
                            whatsapp_language = excluded.whatsapp_language, email_subject = excluded.email_subject,
                            email_body = excluded.email_body, updated_at = excluded.updated_at
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("kind", template.kind().name())
                .param("language", template.language())
                .param("enabled", template.enabled())
                .param("whatsappTemplate", template.whatsappTemplate())
                .param("whatsappLanguage", template.whatsappLanguage())
                .param("subject", template.emailSubject())
                .param("body", template.emailBody())
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public Optional<NotificationSettings> settings() {
        return jdbc.sql("SELECT email_enabled, reply_to, alert_whatsapp, alert_email FROM notification_settings")
                .query((rs, row) -> new NotificationSettings(rs.getBoolean("email_enabled"), rs.getString("reply_to"),
                        rs.getString("alert_whatsapp"), rs.getString("alert_email")))
                .optional();
    }

    @Override
    public void saveSettings(NotificationSettings settings, Instant now) {
        jdbc.sql("""
                        INSERT INTO notification_settings (organization_id, email_enabled, reply_to, alert_whatsapp,
                            alert_email, updated_at)
                        VALUES (:organizationId, :emailEnabled, :replyTo, :alertWhatsapp, :alertEmail, :now)
                        ON CONFLICT (organization_id) DO UPDATE SET email_enabled = excluded.email_enabled,
                            reply_to = excluded.reply_to, alert_whatsapp = excluded.alert_whatsapp,
                            alert_email = excluded.alert_email, updated_at = excluded.updated_at
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .param("emailEnabled", settings.emailEnabled())
                .param("replyTo", settings.replyTo())
                .param("alertWhatsapp", settings.alertWhatsapp())
                .param("alertEmail", settings.alertEmail())
                .param("now", timestamp(now))
                .update();
    }

    @Override
    public Optional<WhatsAppChannel> whatsappChannel() {
        // The key table has no row-level security: the organization is filtered explicitly
        return jdbc.sql("""
                        SELECT c.organization_id, k.channel_key, c.verify_token, c.phone_number_id,
                            c.display_phone_number, c.access_token, c.app_secret, c.enabled, c.created_at,
                            c.updated_at
                        FROM whatsapp_channels c
                        JOIN whatsapp_channel_keys k ON k.organization_id = c.organization_id
                        WHERE c.organization_id = :organizationId
                        """)
                .param("organizationId", TenantContext.requireOrganizationId())
                .query((rs, row) -> WhatsAppChannel.restore(rs.getObject("organization_id", UUID.class),
                        rs.getString("channel_key"), rs.getString("verify_token"), rs.getString("phone_number_id"),
                        rs.getString("display_phone_number"), cipher.decrypt(rs.getString("access_token")),
                        cipher.decrypt(rs.getString("app_secret")), rs.getBoolean("enabled"),
                        instant(rs, "created_at"), instant(rs, "updated_at")))
                .optional();
    }

    @Override
    public void saveWhatsAppChannel(WhatsAppChannel channel) {
        jdbc.sql("""
                        INSERT INTO whatsapp_channel_keys (channel_key, organization_id)
                        VALUES (:channelKey, :organizationId)
                        ON CONFLICT (organization_id) DO NOTHING
                        """)
                .param("channelKey", channel.channelKey())
                .param("organizationId", channel.organizationId())
                .update();
        jdbc.sql("""
                        INSERT INTO whatsapp_channels (organization_id, phone_number_id, display_phone_number,
                            access_token, app_secret, verify_token, enabled, created_at, updated_at)
                        VALUES (:organizationId, :phoneNumberId, :displayPhoneNumber, :accessToken, :appSecret,
                            :verifyToken, :enabled, :createdAt, :updatedAt)
                        ON CONFLICT (organization_id) DO UPDATE SET phone_number_id = excluded.phone_number_id,
                            display_phone_number = excluded.display_phone_number,
                            access_token = excluded.access_token, app_secret = excluded.app_secret,
                            enabled = excluded.enabled, updated_at = excluded.updated_at
                        """)
                .param("organizationId", channel.organizationId())
                .param("phoneNumberId", channel.phoneNumberId())
                .param("displayPhoneNumber", channel.displayPhoneNumber())
                .param("accessToken", cipher.encrypt(channel.accessToken()))
                .param("appSecret", cipher.encrypt(channel.appSecret()))
                .param("verifyToken", channel.verifyToken())
                .param("enabled", channel.enabled())
                .param("createdAt", timestamp(channel.createdAt()))
                .param("updatedAt", timestamp(channel.updatedAt()))
                .update();
    }

    @Override
    public void deleteWhatsAppChannel() {
        UUID organizationId = TenantContext.requireOrganizationId();
        jdbc.sql("DELETE FROM whatsapp_channels WHERE organization_id = :organizationId")
                .param("organizationId", organizationId)
                .update();
        // A new connection gets a new webhook URL: the old one stops answering
        jdbc.sql("DELETE FROM whatsapp_channel_keys WHERE organization_id = :organizationId")
                .param("organizationId", organizationId)
                .update();
    }

    @Override
    public Optional<UUID> organizationOfChannelKey(String channelKey) {
        if (channelKey == null || channelKey.isBlank()) {
            return Optional.empty();
        }
        return jdbc.sql("SELECT organization_id FROM whatsapp_channel_keys WHERE channel_key = :channelKey")
                .param("channelKey", channelKey)
                .query(UUID.class)
                .optional();
    }
}
