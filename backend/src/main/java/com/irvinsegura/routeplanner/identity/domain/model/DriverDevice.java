package com.irvinsegura.routeplanner.identity.domain.model;

import com.irvinsegura.routeplanner.shared.domain.DomainException;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import com.irvinsegura.routeplanner.shared.domain.UnauthenticatedException;
import java.time.Instant;
import java.util.UUID;

/**
 * A driver's phone: pending while its one-time activation link is unused, then signed in to with its device secret
 * and the driver's PIN until someone revokes it.
 *
 * @param activationHash SHA-256 of the activation token; null once activated
 * @param secretHash SHA-256 of the secret the phone keeps; null while pending
 * @param pinHash BCrypt of the PIN; null while pending
 */
public record DriverDevice(
        UUID id,
        UUID driverId,
        String name,
        byte[] activationHash,
        Instant activationExpiresAt,
        byte[] secretHash,
        String pinHash,
        int failedPinAttempts,
        Instant lockedUntil,
        Instant activatedAt,
        Instant lastSeenAt,
        Instant revokedAt,
        UUID createdBy,
        Instant createdAt) {

    public static final int MAX_NAME_LENGTH = 60;

    public static DriverDevice pending(UUID id, UUID driverId, byte[] activationHash, Instant expiresAt, UUID createdBy,
            Instant now) {
        return new DriverDevice(id, driverId, null, activationHash, expiresAt, null, null, 0, null, null, null, null,
                createdBy, now);
    }

    public boolean isActive() {
        return activatedAt != null && revokedAt == null;
    }

    public boolean isLockedAt(Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    /**
     * The phone opened the link and chose a PIN.
     */
    public DriverDevice activated(String deviceName, byte[] newSecretHash, String newPinHash, Instant now) {
        if (activatedAt != null || revokedAt != null || !now.isBefore(activationExpiresAt)) {
            throw new InvalidActivationException();
        }
        String cleanName = deviceName == null || deviceName.isBlank() ? null : deviceName.strip();
        if (cleanName != null && cleanName.length() > MAX_NAME_LENGTH) {
            cleanName = cleanName.substring(0, MAX_NAME_LENGTH);
        }
        return new DriverDevice(id, driverId, cleanName, null, null, newSecretHash, newPinHash, 0, null, now, now,
                null, createdBy, createdAt);
    }

    public DriverDevice signedIn(Instant now) {
        return new DriverDevice(id, driverId, name, activationHash, activationExpiresAt, secretHash, pinHash, 0, null,
                activatedAt, now, revokedAt, createdBy, createdAt);
    }

    public DriverDevice failedPin(LockoutPolicy policy, Instant now) {
        int attempts = failedPinAttempts + 1;
        boolean lock = attempts >= policy.maxFailedAttempts();
        return new DriverDevice(id, driverId, name, activationHash, activationExpiresAt, secretHash, pinHash,
                lock ? 0 : attempts, lock ? now.plus(policy.duration()) : lockedUntil, activatedAt, lastSeenAt,
                revokedAt, createdBy, createdAt);
    }

    public DriverDevice revoked(Instant now) {
        return new DriverDevice(id, driverId, name, activationHash, activationExpiresAt, secretHash, pinHash,
                failedPinAttempts, lockedUntil, activatedAt, lastSeenAt, revokedAt == null ? now : revokedAt,
                createdBy, createdAt);
    }

    /**
     * A PIN has 4 to 8 digits and is not one anybody would try first (1111, 1234, 4321).
     */
    public static void checkPin(String pin) {
        if (pin == null || !pin.matches("\\d{4,8}")) {
            throw new WeakPinException("The PIN must have 4 to 8 digits");
        }
        boolean same = pin.chars().distinct().count() == 1;
        boolean ascending = true;
        boolean descending = true;
        for (int i = 1; i < pin.length(); i++) {
            int step = pin.charAt(i) - pin.charAt(i - 1);
            ascending &= step == 1;
            descending &= step == -1;
        }
        if (same || ascending || descending) {
            throw new WeakPinException("Choose a PIN that is harder to guess");
        }
    }

    public static class InvalidActivationException extends UnauthenticatedException {

        public InvalidActivationException() {
            super("INVALID_ACTIVATION", "The activation link is invalid, was already used or expired; ask for a new one");
        }
    }

    public static class InvalidDeviceCredentialsException extends UnauthenticatedException {

        public InvalidDeviceCredentialsException() {
            super("INVALID_DEVICE_CREDENTIALS", "The PIN is incorrect or this phone is no longer authorized");
        }
    }

    public static class InvalidPinException extends UnauthenticatedException {

        public InvalidPinException() {
            super("INVALID_PIN", "The PIN is incorrect");
        }
    }

    public static class DeviceLockedException extends UnauthenticatedException {

        public DeviceLockedException() {
            super("DEVICE_LOCKED", "Too many wrong PINs; try again in a few minutes");
        }
    }

    public static class WeakPinException extends DomainException {

        public WeakPinException(String message) {
            super("WEAK_PIN", message);
        }
    }

    public static class DriverDeviceNotFoundException extends NotFoundException {

        public DriverDeviceNotFoundException() {
            super("DRIVER_DEVICE_NOT_FOUND", "Driver or device not found");
        }
    }
}
