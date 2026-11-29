/**
 * Day plans: a scenario takes a snapshot of the day's orders and vehicles, the optimizer (Timefold) assigns and
 * orders the stops in the background, and a dispatcher reviews the result, sees why an order was left out, and
 * publishes it. Publishing marks the orders planned and raises
 * {@link com.irvinsegura.routeplanner.planning.PlanPublished}. Each route prints as a route sheet and a load manifest.
 */
@ApplicationModule(displayName = "Planning")
package com.irvinsegura.routeplanner.planning;

import org.springframework.modulith.ApplicationModule;
