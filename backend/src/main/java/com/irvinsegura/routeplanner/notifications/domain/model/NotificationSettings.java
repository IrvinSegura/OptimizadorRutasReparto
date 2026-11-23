package com.irvinsegura.routeplanner.notifications.domain.model;

import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidTemplateException;

/**
 * @param emailEnabled whether customers with an email address get notices by email too
 * @param replyTo where customers' replies to an email go; null leaves the platform's address
 * @param alertWhatsapp a dispatcher's WhatsApp number that receives every alert raised in the panel; null for none
 * @param alertEmail an address that receives every alert too; null for none
 */
public record NotificationSettings(boolean emailEnabled, String replyTo, String alertWhatsapp, String alertEmail) {

    public NotificationSettings {
        replyTo = blankToNull(replyTo);
        alertWhatsapp = blankToNull(alertWhatsapp);
        alertEmail = blankToNull(alertEmail);
        if (replyTo != null && Recipients.email(replyTo).isEmpty()) {
            throw new InvalidTemplateException("The reply-to address is not a valid email");
        }
        if (alertWhatsapp != null && Recipients.whatsappNumber(alertWhatsapp).isEmpty()) {
            throw new InvalidTemplateException("The alerts' WhatsApp number is not a valid Mexican number");
        }
        if (alertEmail != null && Recipients.email(alertEmail).isEmpty()) {
            throw new InvalidTemplateException("The alerts' email address is not valid");
        }
    }

    public NotificationSettings(boolean emailEnabled, String replyTo) {
        this(emailEnabled, replyTo, null, null);
    }

    public static NotificationSettings defaults() {
        return new NotificationSettings(true, null);
    }

    /** Whether alerts go anywhere besides the panel. */
    public boolean alertsLeaveThePanel() {
        return alertWhatsapp != null || alertEmail != null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
