package com.irvinsegura.routeplanner.shared.infrastructure.storage;

import com.irvinsegura.routeplanner.shared.infrastructure.config.StorageConfiguration;
import com.irvinsegura.routeplanner.shared.infrastructure.config.StorageProperties;
import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

/**
 * The S3 adapter against Garage, the same storage docker compose runs: what is put can be found and downloaded through
 * its short-lived link, and only through it.
 */
@Testcontainers
class StorageIntegrationTest {

    private static final String BUCKET = "route-planner-test";
    private static final String ACCESS_KEY = "GK00112233445566778899aabb";
    private static final String SECRET_KEY = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

    @Container
    private static final GenericContainer<?> GARAGE = new GenericContainer<>("dxflrs/garage:v2.5.0")
            .withCommand("/garage", "server", "--single-node", "--default-bucket")
            .withEnv("GARAGE_RPC_SECRET", "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff")
            .withEnv("GARAGE_DEFAULT_BUCKET", BUCKET)
            .withEnv("GARAGE_DEFAULT_ACCESS_KEY", ACCESS_KEY)
            .withEnv("GARAGE_DEFAULT_SECRET_KEY", SECRET_KEY)
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of("..", "docker", "garage", "garage.toml")),
                    "/etc/garage.toml")
            .withExposedPorts(3900)
            .waitingFor(Wait.forLogMessage(".*S3 API server listening.*", 1));

    private static FileStorage storage;

    @BeforeAll
    static void connect() {
        URI endpoint = URI.create("http://" + GARAGE.getHost() + ":" + GARAGE.getMappedPort(3900));
        storage = new StorageConfiguration().s3FileStorage(new StorageProperties("s3", endpoint, null, "garage", BUCKET,
                ACCESS_KEY, SECRET_KEY, true));
    }

    @Test
    void aStoredFileIsDownloadedThroughItsLinkOnly() throws Exception {
        String key = UUID.randomUUID() + "/driver-files/" + UUID.randomUUID();
        byte[] content = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};

        assertThat(storage.exists(key)).isFalse();
        storage.put(key, content, "image/jpeg");
        assertThat(storage.exists(key)).isTrue();

        HttpClient http = HttpClient.newHttpClient();
        URI link = storage.downloadLink(key, Duration.ofMinutes(1));
        HttpResponse<byte[]> download = http.send(HttpRequest.newBuilder(link).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo(content);
        assertThat(download.headers().firstValue("Content-Type")).hasValue("image/jpeg");

        // Without the signature the bucket answers nothing
        URI unsigned = URI.create(link.toString().substring(0, link.toString().indexOf('?')));
        assertThat(http.send(HttpRequest.newBuilder(unsigned).build(), HttpResponse.BodyHandlers.discarding())
                .statusCode()).isEqualTo(403);
    }
}
