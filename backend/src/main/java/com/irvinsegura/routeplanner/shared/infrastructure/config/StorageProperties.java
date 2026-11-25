package com.irvinsegura.routeplanner.shared.infrastructure.config;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where uploaded files live.
 *
 * @param type {@code s3} for any S3-compatible service (Garage, Oracle Object Storage, AWS), {@code memory} for tests
 * @param endpoint the S3 API, e.g. http://localhost:3900 for the local Garage
 * @param publicEndpoint the same API as browsers and phones reach it, which download links point to; null when it is
 *     {@code endpoint} (only differs when the backend reaches storage by an internal name, as in docker compose)
 * @param pathStyle bucket in the path instead of the host name: Garage and Oracle need it
 */
@ConfigurationProperties("routeplanner.storage")
public record StorageProperties(String type, URI endpoint, URI publicEndpoint, String region, String bucket, String accessKey,
        String secretKey, boolean pathStyle) {
}
