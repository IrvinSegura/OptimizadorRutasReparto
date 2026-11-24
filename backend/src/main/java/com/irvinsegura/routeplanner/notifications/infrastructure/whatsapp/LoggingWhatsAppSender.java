package com.irvinsegura.routeplanner.notifications.infrastructure.whatsapp;

import com.irvinsegura.routeplanner.notifications.domain.model.Messages.TemplateMessage;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.NoticeSenders.WhatsAppSender;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development: writes the template to the log instead of sending it, so a whole day can be tried without a Meta
 * account. The number is shortened in the log.
 */
public class LoggingWhatsAppSender implements WhatsAppSender {

    private static final Logger log = LoggerFactory.getLogger(LoggingWhatsAppSender.class);

    @Override
    public String sendTemplate(WhatsAppChannel channel, TemplateMessage message) {
        String to = message.to();
        log.info("WhatsApp (not sent) to …{}: {} [{}] {}", to.substring(Math.max(0, to.length() - 4)),
                message.name(), message.language(), message.parameters());
        return "log-" + UUID.randomUUID();
    }
}
