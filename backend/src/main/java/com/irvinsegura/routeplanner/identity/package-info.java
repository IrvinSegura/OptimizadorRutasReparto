/**
 * Operators of the panel: sign-up, sign-in with lockout, short-lived JWT access tokens and rotating refresh tokens
 * with reuse detection, the team of each organization and invitations to join it. Owns the security configuration of
 * the whole API.
 */
@ApplicationModule(displayName = "Identity")
package com.irvinsegura.routeplanner.identity;

import org.springframework.modulith.ApplicationModule;
