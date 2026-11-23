package com.irvinsegura.routeplanner.notifications.infrastructure.email;

import com.irvinsegura.routeplanner.notifications.domain.model.Messages.EmailMessage;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.EmailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development: writes the email's subject to the log instead of sending it.
 */
public class LoggingEmailSender implements EmailSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

    @Override
    public void send(EmailMessage message) {
        int at = message.to().indexOf('@');
        log.info("Email (not sent) to …{}: {}", at < 0 ? "" : message.to().substring(at), message.subject());
    }
}
