package com.irvinsegura.routeplanner.notifications.domain.port;

/**
 * The public addresses notices and Meta's webhook settings point at, which depend on where the platform runs.
 */
public interface NotificationLinks {

    /**
     * The page a customer opens to follow their stop.
     */
    String trackingUrl(String token);

    /**
     * The store's own page: its suggested order, its orders and deliveries, and reporting a problem.
     */
    String storeUrl(String token);

    /**
     * The URL to paste into Meta's webhook settings for a connected number.
     */
    String whatsappWebhookUrl(String channelKey);

    /**
     * The panel's page that follows a route live, where a dispatcher opens an alert.
     */
    String monitoringUrl(java.util.UUID routeId);
}
