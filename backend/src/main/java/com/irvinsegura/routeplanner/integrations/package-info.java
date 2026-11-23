/**
 * Other systems of the business: API keys with scopes that let them capture orders and follow routes, and webhooks
 * that tell them how deliveries went, signed with HMAC and retried with growing waits for about a day. Reads the
 * other modules through their public APIs and events; never writes to them.
 */
@ApplicationModule(displayName = "Integrations")
package com.irvinsegura.routeplanner.integrations;

import org.springframework.modulith.ApplicationModule;
