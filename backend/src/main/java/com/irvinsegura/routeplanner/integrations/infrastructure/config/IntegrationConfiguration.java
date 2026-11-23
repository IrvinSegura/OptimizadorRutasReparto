package com.irvinsegura.routeplanner.integrations.infrastructure.config;

import com.irvinsegura.routeplanner.integrations.domain.model.WebhookSettings;
import com.irvinsegura.routeplanner.integrations.domain.port.WebhookSender;
import com.irvinsegura.routeplanner.integrations.infrastructure.http.HttpWebhookSender;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IntegrationConfiguration.WebhookProperties.class)
class IntegrationConfiguration {

    @Bean
    WebhookSettings webhookSettings(WebhookProperties properties) {
        return new WebhookSettings(properties.allowHttp(), properties.allowPrivateNetworks(), properties.retention());
    }

    @Bean
    WebhookSender webhookSender(WebhookProperties properties, WebhookSettings settings) {
        return new HttpWebhookSender(properties.timeout(), settings);
    }

    /**
     * @param allowHttp accept http:// endpoints; only locally and in tests
     * @param allowPrivateNetworks let webhooks reach this machine and private networks; only locally and in tests
     * @param timeout how long an endpoint has to answer
     * @param retention how long finished deliveries stay in the history
     */
    @ConfigurationProperties("routeplanner.integrations.webhooks")
    record WebhookProperties(boolean allowHttp, boolean allowPrivateNetworks, Duration timeout, Duration retention) {

        WebhookProperties {
            timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
            retention = retention == null ? Duration.ofDays(30) : retention;
        }
    }
}
