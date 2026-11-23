package com.irvinsegura.routeplanner.notifications.infrastructure.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param trackingUrl the public tracking page; the token of each link is appended to it
 * @param publicApiUrl where Meta reaches this API, for the webhook URL the panel shows
 * @param panelUrl the dispatchers' panel, for the link an alert sent by WhatsApp or email carries
 */
@Validated
@ConfigurationProperties("routeplanner.notifications")
public record NotificationProperties(@NotBlank String trackingUrl, @NotBlank String publicApiUrl,
        @NotBlank String panelUrl, @NotNull @Valid WhatsApp whatsapp, @NotNull @Valid Email email, @NotNull @Valid Push push) {

    public enum Mode {
        /** Really send. */
        SEND,
        /** Write to the log instead: development and tests. */
        LOG
    }

    /**
     * @param baseUrl the Graph API with its version, e.g. https://graph.facebook.com/v23.0
     */
    public record WhatsApp(@NotNull Mode mode, @NotBlank String baseUrl, @NotNull Duration timeout) {
    }

    /**
     * @param from the platform's address customers see the email come from; SMTP settings are spring.mail.*
     */
    public record Email(@NotNull Mode mode, @NotBlank String from) {
    }

    /**
     * Web Push to the drivers' phones. Without keys the app offers no notices and nothing is sent.
     *
     * @param publicKey VAPID public key, base64url (npx web-push generate-vapid-keys)
     * @param privateKey its private key, base64url
     * @param subject how push services reach whoever runs the platform: mailto: or https:
     */
    public record Push(String publicKey, String privateKey, @NotBlank String subject, @NotNull Duration timeout) {

        public boolean enabled() {
            return publicKey != null && !publicKey.isBlank() && privateKey != null && !privateKey.isBlank();
        }
    }
}
