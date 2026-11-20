/**
 * The stores and places deliveries go to: customers, their locations with the point on the map, the hours each one
 * receives on every day of the week, service time and access requirements. Other modules read them through
 * {@link com.irvinsegura.routeplanner.customers.CustomerQueries}.
 */
@ApplicationModule(displayName = "Customers")
package com.irvinsegura.routeplanner.customers;

import org.springframework.modulith.ApplicationModule;
