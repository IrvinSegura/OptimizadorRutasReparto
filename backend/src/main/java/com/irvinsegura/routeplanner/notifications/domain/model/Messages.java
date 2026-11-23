package com.irvinsegura.routeplanner.notifications.domain.model;

import java.util.List;

/**
 * What the senders take.
 */
public final class Messages {

    private Messages() {
    }

    /**
     * An approved WhatsApp template addressed to a number, with its body variables in order.
     *
     * @param to the number in international format without the plus sign
     * @param language the template's language code, e.g. es_MX
     */
    public record TemplateMessage(String to, String name, String language, List<String> parameters) {

        public TemplateMessage {
            parameters = List.copyOf(parameters);
        }
    }

    /**
     * A plain-text email to one customer.
     *
     * @param replyTo null leaves the sender's address
     * @param senderName the organization's name, shown as the sender
     */
    public record EmailMessage(String to, String replyTo, String senderName, String subject, String body) {
    }
}
