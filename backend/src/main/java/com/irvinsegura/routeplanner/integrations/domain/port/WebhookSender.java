package com.irvinsegura.routeplanner.integrations.domain.port;

import java.net.URI;
import java.util.Map;

/**
 * Posts a webhook's body to its endpoint.
 */
public interface WebhookSender {

    /**
     * @return the status the endpoint answered with, whatever it was
     * @throws SendFailedException when no answer came: unreachable, timed out, or an address it must not reach
     */
    int post(URI url, Map<String, String> headers, String body);

    /**
     * @param retryable a later attempt may work (a timeout); not for an address that is never allowed
     */
    class SendFailedException extends RuntimeException {

        private final boolean retryable;

        public SendFailedException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        public boolean retryable() {
            return retryable;
        }
    }
}
