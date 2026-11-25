package com.irvinsegura.routeplanner.shared.infrastructure.config;

import com.irvinsegura.routeplanner.shared.infrastructure.storage.InMemoryFileStorage;
import com.irvinsegura.routeplanner.shared.infrastructure.storage.S3FileStorage;
import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Picks the storage named by {@code routeplanner.storage.type}.
 */
@Configuration(proxyBeanMethods = false)
public class StorageConfiguration {

    @Bean
    @ConditionalOnProperty(name = "routeplanner.storage.type", havingValue = "s3", matchIfMissing = true)
    public FileStorage s3FileStorage(StorageProperties properties) {
        StaticCredentialsProvider credentials = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        Region region = Region.of(properties.region());
        S3Configuration s3 = S3Configuration.builder().pathStyleAccessEnabled(properties.pathStyle()).build();
        S3Client client = S3Client.builder()
                .endpointOverride(properties.endpoint())
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3)
                // Since 2.30 the SDK adds trailing checksums to every upload, which S3-compatible services other
                // than AWS may reject; send them only when an operation requires one
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .httpClient(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(5))
                        .socketTimeout(Duration.ofSeconds(30))
                        .build())
                .build();
        // Signed links carry the host they were signed for, so they must name the one the browser reaches
        URI linkEndpoint = properties.publicEndpoint() != null ? properties.publicEndpoint() : properties.endpoint();
        S3Presigner presigner = S3Presigner.builder()
                .endpointOverride(linkEndpoint)
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3)
                .build();
        return new S3FileStorage(client, presigner, properties.bucket());
    }

    @Bean
    @ConditionalOnProperty(name = "routeplanner.storage.type", havingValue = "memory")
    FileStorage inMemoryFileStorage() {
        return new InMemoryFileStorage();
    }
}
