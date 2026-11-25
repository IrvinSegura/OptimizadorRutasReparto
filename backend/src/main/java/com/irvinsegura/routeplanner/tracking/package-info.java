/**
 * Where the trucks are. Drivers' phones send their GPS in batches; the module keeps the trustworthy points, the last
 * position of each route and the estimated arrival at every stop still to visit, and tells the phone when the truck
 * has been standing at a customer long enough to mark the arrival. Dispatchers watch it all live through one stream
 * of server-sent events per day. Routes and stops are read from dispatch, whose events also refresh the estimates.
 *
 * <p>The customer's public page (the tracking-page app, {@code /api/v1/public/track/{token}}) is not here: it lives
 * in notifications ({@code notifications.application.portal}), because it is built on the notice's link, rating and
 * requests.
 * This module only feeds it positions and estimates through {@link TrackingQueries}.
 */
@ApplicationModule(displayName = "Tracking")
package com.irvinsegura.routeplanner.tracking;

import org.springframework.modulith.ApplicationModule;
