package com.irvinsegura.routeplanner.notifications.infrastructure.config;

import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushSender;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.EmailSender;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.WhatsAppSender;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationLinks;
import com.irvinsegura.routeplanner.notifications.infrastructure.config.NotificationProperties.Mode;
import com.irvinsegura.routeplanner.notifications.infrastructure.email.LoggingEmailSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.email.SmtpEmailSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.push.DisabledPushSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.push.WebPushSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.whatsapp.GraphWhatsAppSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.whatsapp.LoggingWhatsAppSender;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class NotificationConfiguration {

    @Bean
    WhatsAppSender whatsAppSender(NotificationProperties properties, JsonMapper json) {
        NotificationProperties.WhatsApp whatsapp = properties.whatsapp();
        if (whatsapp.mode() == Mode.LOG) {
            return new LoggingWhatsAppSender();
        }
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return new GraphWhatsAppSender(http, json, whatsapp.baseUrl(), whatsapp.timeout());
    }

    @Bean
    EmailSender emailSender(NotificationProperties properties, ObjectProvider<JavaMailSender> mail) {
        if (properties.email().mode() == Mode.LOG) {
            return new LoggingEmailSender();
        }
        JavaMailSender sender = mail.getIfAvailable();
        if (sender == null) {
            throw new IllegalStateException("Sending email needs spring.mail.host (SMTP_HOST)");
        }
        // Tracking and store pages share a site; the panel is the other one an email links to
        Set<String> trusted = Stream.of(properties.trackingUrl(), properties.panelUrl())
                .map(SmtpEmailSender::originOf)
                .collect(Collectors.toSet());
        return new SmtpEmailSender(sender, properties.email().from(), trusted);
    }

    @Bean
    PushSender pushSender(NotificationProperties properties, JsonMapper json, Clock clock) {
        NotificationProperties.Push push = properties.push();
        if (!push.enabled()) {
            return new DisabledPushSender();
        }
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return new WebPushSender(http, json, push.publicKey(), push.privateKey(), push.subject(), push.timeout(),
                clock);
    }

    @Bean
    NotificationLinks notificationLinks(NotificationProperties properties) {
        String tracking = properties.trackingUrl();
        // The store's page is served by the same app: /t/ next to the tracking page's /s/
        String store = tracking.endsWith("/s/") ? tracking.substring(0, tracking.length() - 3) + "/t/"
                : tracking.replaceAll("/+$", "") + "/t/";
        String api = properties.publicApiUrl().replaceAll("/+$", "");
        String panel = properties.panelUrl().replaceAll("/+$", "");
        return new NotificationLinks() {
            @Override
            public String trackingUrl(String token) {
                return tracking + token;
            }

            @Override
            public String storeUrl(String token) {
                return store + token;
            }

            @Override
            public String whatsappWebhookUrl(String channelKey) {
                return api + "/api/v1/webhooks/whatsapp/" + channelKey;
            }

            @Override
            public String monitoringUrl(java.util.UUID routeId) {
                return panel + "/monitoreo?ruta=" + routeId;
            }
        };
    }
}
