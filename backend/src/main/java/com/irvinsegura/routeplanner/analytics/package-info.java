/**
 * How the days went and what to learn from them. Keeps its own read model, one fact per route and per stop, rebuilt
 * from dispatch whenever a route changes and every night, so reports over a quarter are one grouped query and keep
 * what the sources forget (GPS points expire). From it come the results for a period (deliveries on time, OTIF,
 * failures and why, kilometers planned and driven, cost per delivery, use of the trucks, the customers' ratings), by
 * day, driver and customer, a heat map of deliveries and failures, and an Excel workbook. It also forecasts which
 * stores will order on a day and how much, from their weekday habit or, for irregular ones, Croston's method, shown
 * as a suggestion and used by sales to prefill the rep's order. Never writes to other modules.
 */
@ApplicationModule(displayName = "Analytics")
package com.irvinsegura.routeplanner.analytics;

import org.springframework.modulith.ApplicationModule;
