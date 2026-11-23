package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.fleet.FleetQueries.DriverDetails;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice.DeviceLockedException;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice.DriverDeviceNotFoundException;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice.InvalidActivationException;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice.InvalidDeviceCredentialsException;
import com.irvinsegura.routeplanner.identity.domain.model.DriverDevice.InvalidPinException;
import com.irvinsegura.routeplanner.identity.domain.model.LockoutPolicy;
import com.irvinsegura.routeplanner.identity.domain.port.AccessTokenIssuer;
import com.irvinsegura.routeplanner.identity.domain.port.AccessTokenIssuer.IssuedAccessToken;
import com.irvinsegura.routeplanner.identity.domain.port.DriverDeviceRepository;
import com.irvinsegura.routeplanner.identity.domain.port.PasswordHasher;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drivers' phones: one-time activation links, PIN sign-in and revocation.
 * <p>
 * The activation token and the sign-in carry the organization id in clear next to their secret part, so the device
 * is looked up inside that organization's row-level security scope; a wrong organization id simply finds nothing.
 */
@Service
public class DriverDeviceService {

    private static final char ORGANIZATION_SEPARATOR = '.';
    // Revoking a phone takes effect within this long on requests already authenticated
    private static final Duration ACTIVE_CACHE_TTL = Duration.ofSeconds(30);

    private final DriverDeviceRepository devices;
    private final FleetQueries fleet;
    private final PasswordHasher hasher;
    private final AccessTokenIssuer tokens;
    private final LockoutPolicy lockout;
    private final Clock clock;
    private final Duration activationTtl;
    private final TransactionTemplate transactions;
    private final Cache<UUID, Boolean> activeDevices = Caffeine.newBuilder()
            .expireAfterWrite(ACTIVE_CACHE_TTL)
            .maximumSize(10_000)
            .build();
    // Compared against when the device is unknown, so timing does not reveal which device ids exist
    private final String unknownDevicePinHash;

    DriverDeviceService(DriverDeviceRepository devices, FleetQueries fleet, PasswordHasher hasher,
            AccessTokenIssuer tokens, LockoutPolicy lockout, Clock clock,
            @Value("${routeplanner.identity.driver-activation-ttl}") Duration activationTtl,
            PlatformTransactionManager transactionManager) {
        this.devices = devices;
        this.fleet = fleet;
        this.hasher = hasher;
        this.tokens = tokens;
        this.lockout = lockout;
        this.clock = clock;
        this.activationTtl = activationTtl;
        this.transactions = new TransactionTemplate(transactionManager);
        this.unknownDevicePinHash = hasher.hash(SecretTokens.generate());
    }

    /**
     * @param token goes in the link the driver opens; it is shown once and never stored
     */
    public record Activation(String token, Instant expiresAt) {
    }

    /**
     * @param deviceSecret the phone keeps it and sends it with the PIN on every sign-in
     */
    public record DriverSession(String accessToken, Instant expiresAt, UUID organizationId, UUID driverId,
            String driverName, UUID deviceId, String deviceSecret) {
    }

    public record DeviceView(UUID id, String name, Instant activatedAt, Instant lastSeenAt, Instant revokedAt) {
    }

    /**
     * A new one-time link for a driver to activate a phone; earlier unused links stop working.
     */
    @Transactional
    public Activation startActivation(UUID driverId, UUID requestedBy) {
        requireDriver(driverId);
        devices.deletePendingOf(driverId);
        String secret = SecretTokens.generate();
        Instant now = clock.instant();
        Instant expiresAt = now.plus(activationTtl);
        devices.insert(DriverDevice.pending(Ids.newId(), driverId, SecretTokens.hash(secret), expiresAt, requestedBy,
                now));
        return new Activation(TenantContext.requireOrganizationId() + String.valueOf(ORGANIZATION_SEPARATOR) + secret,
                expiresAt);
    }

    /**
     * The phone opened the link: it gets its device secret and a first session.
     */
    public DriverSession activate(String token, String pin, String deviceName) {
        DriverDevice.checkPin(pin);
        int separator = token == null ? -1 : token.indexOf(ORGANIZATION_SEPARATOR);
        UUID organizationId = separator < 0 ? null : parseUuid(token.substring(0, separator));
        if (organizationId == null) {
            throw new InvalidActivationException();
        }
        String secret = token.substring(separator + 1);
        // Hashed outside the transaction: BCrypt takes a while and the row stays locked meanwhile otherwise
        String pinHash = hasher.hash(pin);
        String deviceSecret = SecretTokens.generate();
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            DriverDevice pending = devices.findByActivationHashForUpdate(SecretTokens.hash(secret))
                    .orElseThrow(InvalidActivationException::new);
            DriverDetails driver = fleet.driver(pending.driverId()).orElseThrow(InvalidActivationException::new);
            DriverDevice active = pending.activated(deviceName, SecretTokens.hash(deviceSecret), pinHash,
                    clock.instant());
            devices.update(active);
            IssuedAccessToken access = tokens.issueForDriver(driver.id(), organizationId, active.id());
            return new DriverSession(access.value(), access.expiresAt(), organizationId, driver.id(),
                    driver.fullName(), active.id(), deviceSecret);
        }));
    }

    /**
     * Signs in on an activated phone with its secret and the driver's PIN. Wrong PINs count towards a lockout of
     * the device. A wrong secret, an unknown or a revoked device all answer {@code INVALID_DEVICE_CREDENTIALS}; only
     * the phone holding the right secret learns that its PIN was wrong ({@code INVALID_PIN}).
     */
    public DriverSession signIn(UUID organizationId, UUID deviceId, String deviceSecret, String pin) {
        return TenantContext.callAs(organizationId, () -> {
            SignInOutcome outcome = transactions.execute(status -> attemptSignIn(deviceId, deviceSecret, pin));
            return switch (outcome) {
                case SignInOutcome.Success success -> success.session();
                case SignInOutcome.Locked locked -> throw new DeviceLockedException();
                case SignInOutcome.Rejected rejected -> throw new InvalidDeviceCredentialsException();
                case SignInOutcome.WrongPin wrongPin -> throw new InvalidPinException();
            };
        });
    }

    // The failed attempt must be saved, so the transaction ends normally and the caller throws afterwards
    private SignInOutcome attemptSignIn(UUID deviceId, String deviceSecret, String pin) {
        Optional<DriverDevice> found = devices.findByIdForUpdate(deviceId);
        if (found.isEmpty() || !found.get().isActive() || !SecretTokens.matches(deviceSecret, found.get().secretHash())) {
            hasher.matches(pin == null ? "" : pin, unknownDevicePinHash);
            return new SignInOutcome.Rejected();
        }
        DriverDevice device = found.get();
        Instant now = clock.instant();
        if (device.isLockedAt(now)) {
            return new SignInOutcome.Locked();
        }
        if (pin == null || !hasher.matches(pin, device.pinHash())) {
            DriverDevice failed = device.failedPin(lockout, now);
            devices.update(failed);
            // The secret proved this is the phone itself: telling it the PIN was wrong reveals nothing
            return failed.isLockedAt(now) ? new SignInOutcome.Locked() : new SignInOutcome.WrongPin();
        }
        Optional<DriverDetails> driver = fleet.driver(device.driverId());
        if (driver.isEmpty()) {
            return new SignInOutcome.Rejected();
        }
        devices.update(device.signedIn(now));
        UUID organizationId = TenantContext.requireOrganizationId();
        IssuedAccessToken access = tokens.issueForDriver(device.driverId(), organizationId, device.id());
        return new SignInOutcome.Success(new DriverSession(access.value(), access.expiresAt(), organizationId,
                device.driverId(), driver.get().fullName(), device.id(), null));
    }

    private sealed interface SignInOutcome {

        record Success(DriverSession session) implements SignInOutcome {
        }

        record Locked() implements SignInOutcome {
        }

        record WrongPin() implements SignInOutcome {
        }

        record Rejected() implements SignInOutcome {
        }
    }

    @Transactional(readOnly = true)
    public List<DeviceView> devicesOf(UUID driverId) {
        requireDriver(driverId);
        return devices.activatedOf(driverId).stream()
                .map(device -> new DeviceView(device.id(), device.name(), device.activatedAt(), device.lastSeenAt(),
                        device.revokedAt()))
                .toList();
    }

    /**
     * The phone stops working at once: its sessions are refused and it cannot sign in again.
     */
    @Transactional
    public void revoke(UUID driverId, UUID deviceId) {
        DriverDevice device = devices.findByIdForUpdate(deviceId)
                .filter(found -> found.driverId().equals(driverId))
                .orElseThrow(DriverDeviceNotFoundException::new);
        devices.update(device.revoked(clock.instant()));
        activeDevices.invalidate(deviceId);
    }

    /**
     * Whether a phone may still use its session; the organization must be bound. Cached for a few seconds, since
     * it is asked on every request the phone makes.
     */
    public boolean isActive(UUID deviceId) {
        return activeDevices.get(deviceId,
                id -> Boolean.TRUE.equals(transactions.execute(status -> devices.isActive(id))));
    }

    private void requireDriver(UUID driverId) {
        if (fleet.driver(driverId).isEmpty()) {
            throw new DriverDeviceNotFoundException();
        }
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
