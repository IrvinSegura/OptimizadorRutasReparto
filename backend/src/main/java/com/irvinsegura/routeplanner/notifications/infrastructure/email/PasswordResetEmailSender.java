package com.irvinsegura.routeplanner.notifications.infrastructure.email;

import com.irvinsegura.routeplanner.identity.PasswordResetMailer;
import com.irvinsegura.routeplanner.notifications.domain.model.Messages.EmailMessage;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.EmailSender;
import com.irvinsegura.routeplanner.notifications.infrastructure.config.NotificationProperties;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Emails the link to choose a new password, from the platform's address. Runs apart from the request, so how long the
 * mail server takes does not tell whether the email had an account.
 */
@Component
class PasswordResetEmailSender implements PasswordResetMailer {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetEmailSender.class);

    private final EmailSender email;
    private final NotificationProperties properties;

    PasswordResetEmailSender(EmailSender email, NotificationProperties properties) {
        this.email = email;
        this.properties = properties;
    }

    @Async
    @Override
    public void sendResetLink(String to, String displayName, String link, Duration validity) {
        if (properties.email().mode() == NotificationProperties.Mode.LOG) {
            // Development only: no mail leaves, so the link is the only way to try the page
            log.info("Password reset link (email not sent): {}", link);
        }
        String greeting = displayName == null || displayName.isBlank() ? "Hola" : "Hola, " + displayName.strip();
        String body = """
                %s:

                Alguien pidió cambiar la contraseña de tu cuenta del Planeador de rutas. Para elegir una nueva, abre \
                este enlace:

                %s

                Funciona una sola vez durante los próximos %d minutos. Al cambiarla se cierran las sesiones abiertas.

                Si no fuiste tú, ignora este correo: tu contraseña sigue igual.
                """.formatted(greeting, link, validity.toMinutes());
        email.send(new EmailMessage(to, null, "Planeador de rutas", "Cambia tu contraseña", body));
    }
}
