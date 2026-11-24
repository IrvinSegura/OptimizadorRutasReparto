/**
 * What has to be delivered or picked up: orders captured by hand or imported from spreadsheets, their state from
 * pending to delivered, cancellations and rescheduling. Planning reads them through
 * {@link com.irvinsegura.routeplanner.orders.OrderQueries} and marks them planned through
 * {@link com.irvinsegura.routeplanner.orders.OrderPlanning}.
 */
@ApplicationModule(displayName = "Orders")
package com.irvinsegura.routeplanner.orders;

import org.springframework.modulith.ApplicationModule;
