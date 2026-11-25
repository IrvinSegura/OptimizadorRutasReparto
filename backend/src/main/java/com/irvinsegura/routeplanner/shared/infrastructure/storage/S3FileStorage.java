package com.irvinsegura.routeplanner.shared.infrastructure.storage;

import com.irvinsegura.routeplanner.shared.domain.UnavailableException;
import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

/**
 * Any S3-compatible service. Download links are signed locally (SigV4), so making one costs no request.
 */
public class S3FileStorage implements FileStorage {

    private final S3Client client;
    private final S3Presigner presigner;
    private final String bucket;

    public S3FileStorage(S3Client client, S3Presigner presigner, String bucket) {
        this.client = client;
        this.presigner = presigner;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).build(),
                    RequestBody.fromBytes(content));
        } catch (SdkException e) {
            throw new StorageUnavailableException(e);
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw new StorageUnavailableException(e);
        } catch (SdkException e) {
            throw new StorageUnavailableException(e);
        }
    }

    @Override
    public URI downloadLink(String key, Duration validFor) {
        GetObjectPresignRequest request = GetObjectPresignRequest.builder()
                .signatureDuration(validFor)
                .getObjectRequest(get -> get.bucket(bucket).key(key))
                .build();
        try {
            return presigner.presignGetObject(request).url().toURI();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException("The storage endpoint produced an invalid link", e);
        }
    }

    static class StorageUnavailableException extends UnavailableException {

        StorageUnavailableException(Throwable cause) {
            super("STORAGE_UNAVAILABLE", "File storage cannot be reached; try again in a moment");
            initCause(cause);
        }
    }
}
