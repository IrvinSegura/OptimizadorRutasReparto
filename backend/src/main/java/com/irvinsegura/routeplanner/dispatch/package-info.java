/**
 * The day on the street: published plans become routes with their stops, drivers start them, arrive, deliver with a
 * proof (photo, signature, payment) or report a failure or an incident, and count the cash at the end. Phones send
 * their actions in batches when they have signal; each one is applied once by the id the phone gave it. Dispatchers
 * follow the routes, move pending stops between them and resolve incidents. Changes are announced as
 * {@link com.irvinsegura.routeplanner.dispatch.DispatchEvent}s; tracking reads routes through
 * {@link com.irvinsegura.routeplanner.dispatch.DispatchQueries}.
 */
@ApplicationModule(displayName = "Dispatch")
package com.irvinsegura.routeplanner.dispatch;

import org.springframework.modulith.ApplicationModule;
