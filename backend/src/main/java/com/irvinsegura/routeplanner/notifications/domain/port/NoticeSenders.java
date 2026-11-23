package com.irvinsegura.routeplanner.notifications.domain.port;

import com.irvinsegura.routeplanner.notifications.domain.model.Messages.EmailMessage;
import com.irvinsegura.routeplanner.notifications.domain.model.Messages.TemplateMessage;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;

/**
 * The providers that carry notices to customers.
 */
public final class NoticeSenders {

    private NoticeSenders() {
    }

    /**
     * Sends approved templates as the business, through the WhatsApp Cloud API.
     */
    public interface WhatsAppSender {

        /**
         * @return the id WhatsApp gave the message, which its status reports refer to
         * @throws SendFailedException retryable when sending may work later (network, rate limit, Meta's errors),
         *         not retryable when Meta refused it for good (bad token, unknown or unapproved template)
         */
        String sendTemplate(WhatsAppChannel channel, TemplateMessage message);
    }

    public interface EmailSender {

        /**
         * @throws SendFailedException retryable when the mail server may take it later
         */
        void send(EmailMessage message);
    }

    public static final class SendFailedException extends RuntimeException {

        private final boolean retryable;

        public SendFailedException(String message, boolean retryable, Throwable cause) {
            super(message, cause);
            this.retryable = retryable;
        }

        public boolean retryable() {
            return retryable;
        }
    }
}
