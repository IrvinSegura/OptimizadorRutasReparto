package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.domain.port.DriverFileRepository.DriverFile;
import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import java.net.URI;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Short-lived download links to the photos and signatures drivers upload.
 */
@Component
class FileLinks {

    private static final Duration LINK_TTL = Duration.ofMinutes(10);

    private final FileStorage storage;

    FileLinks(FileStorage storage) {
        this.storage = storage;
    }

    /**
     * A link that works for a few minutes, or null for a file that is not stored.
     */
    URI link(DriverFile file) {
        return file == null ? null : storage.downloadLink(file.storageKey(), LINK_TTL);
    }
}
