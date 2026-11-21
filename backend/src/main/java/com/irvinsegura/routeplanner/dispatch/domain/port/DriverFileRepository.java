package com.irvinsegura.routeplanner.dispatch.domain.port;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Photos and signatures drivers uploaded, by the id their phone gave them.
 */
public interface DriverFileRepository {

    record DriverFile(UUID id, UUID driverId, String storageKey, String contentType, int sizeBytes,
            Instant uploadedAt) {
    }

    /**
     * @return false if a file with that id was uploaded before
     */
    boolean insertIfAbsent(DriverFile file);

    Optional<DriverFile> file(UUID id);

    Map<UUID, DriverFile> files(Collection<UUID> ids);

    /**
     * Which of the ids a driver uploaded.
     */
    Set<UUID> uploadedBy(UUID driverId, Collection<UUID> ids);
}
