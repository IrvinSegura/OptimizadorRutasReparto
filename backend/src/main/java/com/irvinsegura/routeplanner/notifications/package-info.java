/**
 * The customer and the dispatcher hear about the day without asking. Customers get a WhatsApp message (an approved
 * template) or an email when their route starts, when they are the next stop and when the delivery is done or fails,
 * each once per stop, kind and channel, retried with growing waits when the provider is down. Each notice carries a
 * link to a public page that shows the estimate live, the truck when it is coming to that customer, and lets the
 * customer rate the delivery: that page's API lives here, not in tracking, since it is built on this module's links,
 * ratings, requests and alerts. The public pages (the tracking page and the store portal, both served by the
 * tracking-page app) sit in the {@code portal} subpackages of {@code application} and {@code web}; a module of their
 * own would have to open most of this one or depend on it both ways. Each store also has its own
 * link to a portal with its deliveries, a way to report a problem and the suggested order sales sends the day before
 * ({@link com.irvinsegura.routeplanner.notifications.StoreOrders}, implemented by sales so this module does not
 * depend on it). Dispatchers get alerts in the panel for late stops, detours, deliveries recorded away
 * from the customer and failed stops. Routes come from dispatch, estimates and positions from tracking, contacts from
 * customers.
 */
@ApplicationModule(displayName = "Notifications")
package com.irvinsegura.routeplanner.notifications;

import org.springframework.modulith.ApplicationModule;
