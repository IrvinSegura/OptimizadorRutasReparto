package com.irvinsegura.routeplanner.identity.domain.port;

import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's driver phones.
 */
public interface DriverDeviceRepository {

    void insert(DriverDevice device);

    void update(DriverDevice device);

    Optional<DriverDevice> findByIdForUpdate(UUID id);

    Optional<DriverDevice> findByActivationHashForUpdate(byte[] activationHash);

    /**
     * Activated devices, newest first; links nobody used are left out.
     */
    List<DriverDevice> activatedOf(UUID driverId);

    /**
     * Drops the driver's unused links, so only the newest one works.
     */
    void deletePendingOf(UUID driverId);

    boolean isActive(UUID deviceId);
}
