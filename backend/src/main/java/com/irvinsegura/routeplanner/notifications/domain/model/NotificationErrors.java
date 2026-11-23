package com.irvinsegura.routeplanner.notifications.domain.model;

import com.irvinsegura.routeplanner.shared.domain.ConflictException;
import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.ForbiddenException;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import java.util.UUID;

/**
 * What can go wrong configuring notices, following a delivery from the public page and handling alerts.
 */
public final class NotificationErrors {

    private NotificationErrors() {
    }

    public static final class InvalidTemplateException extends DomainException {

        public InvalidTemplateException(String message) {
            super("INVALID_NOTIFICATION_TEMPLATE", message);
        }
    }

    public static final class InvalidWhatsAppChannelException extends DomainException {

        public InvalidWhatsAppChannelException(String message) {
            super("INVALID_WHATSAPP_CHANNEL", message);
        }
    }

    public static final class WhatsAppChannelNotFoundException extends NotFoundException {

        public WhatsAppChannelNotFoundException() {
            super("WHATSAPP_CHANNEL_NOT_FOUND", "No WhatsApp number is connected");
        }
    }

    /**
     * The link is unknown or expired, which look the same: nothing tells a guesser which links exist.
     */
    public static final class TrackingLinkNotFoundException extends NotFoundException {

        public TrackingLinkNotFoundException() {
            super("TRACKING_LINK_NOT_FOUND", "This tracking link does not exist or has expired");
        }
    }

    public static final class StoreLinkNotFoundException extends NotFoundException {

        public StoreLinkNotFoundException() {
            super("STORE_LINK_NOT_FOUND", "This store link does not exist or has expired");
        }
    }

    public static final class InvalidRatingException extends DomainException {

        public InvalidRatingException(String message) {
            super("INVALID_RATING", message);
        }
    }

    public static final class RatingNotOpenException extends ConflictException {

        public RatingNotOpenException() {
            super("RATING_NOT_OPEN", "The delivery can be rated once it is done");
        }
    }

    public static final class AlreadyRatedException extends ConflictException {

        public AlreadyRatedException() {
            super("ALREADY_RATED", "This delivery was already rated");
        }
    }

    public static final class InvalidCustomerRequestException extends DomainException {

        public InvalidCustomerRequestException(String message) {
            super("INVALID_CUSTOMER_REQUEST", message);
        }
    }

    public static final class InvalidPushSubscriptionException extends DomainException {

        public InvalidPushSubscriptionException(String message) {
            super("INVALID_PUSH_SUBSCRIPTION", message);
        }
    }

    /**
     * The stop is past the point where that request makes sense: a delivered stop cannot be put off, and a problem
     * with the goods comes after the delivery.
     */
    public static final class RequestNotOpenException extends ConflictException {

        public RequestNotOpenException(String message) {
            super("REQUEST_NOT_OPEN", message);
        }
    }

    public static final class TooManyRequestsException extends ConflictException {

        public TooManyRequestsException() {
            super("TOO_MANY_REQUESTS", "This delivery already has several messages; call the office instead");
        }
    }

    public static final class CustomerRequestNotFoundException extends NotFoundException {

        public CustomerRequestNotFoundException() {
            super("CUSTOMER_REQUEST_NOT_FOUND", "Customer request not found");
        }
    }

    public static final class AlreadyRepliedException extends ConflictException {

        public AlreadyRepliedException() {
            super("ALREADY_REPLIED", "This request was already answered");
        }
    }

    public static final class AlertNotFoundException extends NotFoundException {

        public AlertNotFoundException(UUID alertId) {
            super("ALERT_NOT_FOUND", "Alert %s not found".formatted(alertId));
        }
    }

    /**
     * A webhook call that does not come from Meta: unknown channel, wrong verify token or a bad signature.
     */
    public static final class WebhookRejectedException extends ForbiddenException {

        public WebhookRejectedException() {
            super("WEBHOOK_REJECTED", "The webhook call could not be verified");
        }
    }
}
