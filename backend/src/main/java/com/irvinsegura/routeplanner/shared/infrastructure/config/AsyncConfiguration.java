package com.irvinsegura.routeplanner.shared.infrastructure.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * Lets event listeners run after the transaction that raised the event, on Boot's task executor (virtual threads), so
 * slow work such as geocoding an import does not hold up the request.
 */
@Configuration(proxyBeanMethods = false)
@EnableAsync
class AsyncConfiguration {
}
