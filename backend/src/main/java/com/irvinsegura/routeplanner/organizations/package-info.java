/**
 * Organizations (tenants): the distributors that use the platform, who belongs to each one and with which role, and
 * the operating settings the rest of the modules read (time zone, currency, capacity dimensions, costs and delivery
 * rules). Other modules use the {@link com.irvinsegura.routeplanner.organizations.Organizations} API.
 */
@ApplicationModule(displayName = "Organizations")
package com.irvinsegura.routeplanner.organizations;

import org.springframework.modulith.ApplicationModule;
