package com.irvinsegura.routeplanner.integrations.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;

/**
 * What can go wrong setting up an integration.
 */
public final class IntegrationErrors {

    private IntegrationErrors() {
    }

    /** Something an organization asked for that cannot be: a bad URL, an unknown scope or event. */
    public static class InvalidIntegrationException extends DomainException {

        public InvalidIntegrationException(String code, String message) {
            super(code, message);
        }
    }

    public static class ApiKeyNotFoundException extends NotFoundException {

        public ApiKeyNotFoundException() {
            super("API_KEY_NOT_FOUND", "There is no such API key");
        }
    }

    public static class WebhookNotFoundException extends NotFoundException {

        public WebhookNotFoundException() {
            super("WEBHOOK_NOT_FOUND", "There is no such webhook");
        }
    }

    public static class DeliveryNotFoundException extends NotFoundException {

        public DeliveryNotFoundException() {
            super("WEBHOOK_DELIVERY_NOT_FOUND", "There is no such webhook delivery");
        }
    }
}
