/**
 * Pre-sales: sales reps who visit the stores to take tomorrow's orders. Each store's location has a visit plan (how
 * often, on which weekdays, how long a visit takes); a territory plan, solved with Timefold in the background, gives
 * every store a rep and its days over a four-week cycle with even, compact days and as few changes as possible. Each
 * day the visits due become one route per rep, ordered by the planning module's {@link
 * com.irvinsegura.routeplanner.planning.VisitSequencer}, and the orders the reps take in the driver app enter the
 * orders module for the next day through {@link com.irvinsegura.routeplanner.orders.OrderIntake}. Stores no rep
 * visits that day can get their usual order the day before instead (auto-orders): the forecast's quantities go out
 * by WhatsApp or email, and what the store confirms from its portal enters the orders module the same way.
 */
@ApplicationModule(displayName = "Sales")
package com.irvinsegura.routeplanner.sales;

import org.springframework.modulith.ApplicationModule;
