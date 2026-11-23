package com.irvinsegura.routeplanner.integrations.domain.model;

import java.time.Duration;

/**
 * How webhooks behave on this platform.
 *
 * @param allowHttp accept plain http:// endpoints; only for local development and tests
 * @param allowPrivateNetworks let webhooks reach this machine and private networks; only for local development and
 *     tests, where the receiver runs next to the platform
 * @param retention how long finished deliveries stay in the history
 */
public record WebhookSettings(boolean allowHttp, boolean allowPrivateNetworks, Duration retention) {
}
