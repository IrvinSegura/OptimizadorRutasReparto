package com.irvinsegura.routeplanner.shared.infrastructure.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param encryptionKey base64 of 32 random bytes; losing it makes every stored secret unreadable
 */
@Validated
@ConfigurationProperties("routeplanner.secrets")
public record SecretsProperties(@NotBlank String encryptionKey) {
}
