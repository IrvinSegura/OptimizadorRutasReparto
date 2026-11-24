package com.irvinsegura.routeplanner.organizations.application;

import com.irvinsegura.routeplanner.organizations.Brand;
import com.irvinsegura.routeplanner.organizations.Member;
import com.irvinsegura.routeplanner.organizations.MemberNotFoundException;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Membership;
import com.irvinsegura.routeplanner.organizations.OrganizationMembership;
import com.irvinsegura.routeplanner.organizations.OrganizationRole;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.organizations.domain.model.BrandColor;
import com.irvinsegura.routeplanner.organizations.domain.model.CapacityDimension;
import com.irvinsegura.routeplanner.organizations.domain.model.ContactPhone;
import com.irvinsegura.routeplanner.organizations.domain.model.InvalidSettingsException;
import com.irvinsegura.routeplanner.organizations.domain.model.Organization;
import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationNotFoundException;
import com.irvinsegura.routeplanner.organizations.domain.model.OrganizationSettings;
import com.irvinsegura.routeplanner.organizations.domain.model.OwnerIsPermanentException;
import com.irvinsegura.routeplanner.organizations.domain.port.MemberRepository;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationRepository;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationRepository.BrandRow;
import com.irvinsegura.routeplanner.organizations.domain.port.OrganizationSettingsRepository;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.storage.FileStorage;
import com.irvinsegura.routeplanner.shared.storage.ImageTypes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrganizationService implements Organizations {

    public static final int MAX_LOGO_BYTES = 1024 * 1024;
    // The tracking page reads the organization again at least every minute, well inside this
    private static final Duration LOGO_LINK_TTL = Duration.ofHours(1);

    private final OrganizationRepository organizations;
    private final MemberRepository members;
    private final OrganizationSettingsRepository settings;
    private final FileStorage storage;
    private final Clock clock;

    OrganizationService(OrganizationRepository organizations, MemberRepository members,
            OrganizationSettingsRepository settings, FileStorage storage, Clock clock) {
        this.organizations = organizations;
        this.members = members;
        this.settings = settings;
        this.storage = storage;
        this.clock = clock;
    }

    // Joins the caller's transaction, so a failed sign-up leaves neither an organization nor a member behind
    @Override
    @Transactional
    public Membership createWithOwner(String organizationName, String timeZone, UUID ownerUserId) {
        Instant now = clock.instant();
        Organization organization = Organization.create(Ids.newId(), organizationName, now);
        // Validated before anything is written, so a wrong time zone fails the whole sign-up cleanly
        OrganizationSettings defaults = OrganizationSettings.defaultsFor(organization.id(), timeZone, now);
        organizations.insert(organization);
        members.add(organization.id(), ownerUserId, OrganizationRole.OWNER, now);
        settings.insertForNewOrganization(defaults);
        return new Membership(organization.id(), OrganizationRole.OWNER);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Membership> defaultMembershipOf(UUID userId) {
        return members.findOldestOf(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Membership> membershipOf(UUID userId, UUID organizationId) {
        return members.find(userId, organizationId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrganizationMembership> membershipsOf(UUID userId) {
        return members.membershipsOf(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Member> members(UUID organizationId) {
        return members.list(organizationId);
    }

    @Override
    @Transactional
    public Membership addMember(UUID organizationId, UUID userId, OrganizationRole role) {
        if (role == OrganizationRole.OWNER) {
            throw new OwnerIsPermanentException();
        }
        load(organizationId);
        return members.find(userId, organizationId).orElseGet(() -> {
            members.add(organizationId, userId, role, clock.instant());
            return new Membership(organizationId, role);
        });
    }

    @Override
    @Transactional
    public void changeRole(UUID organizationId, UUID userId, OrganizationRole role) {
        Membership current = members.find(userId, organizationId).orElseThrow(MemberNotFoundException::new);
        if (role == OrganizationRole.OWNER || current.role() == OrganizationRole.OWNER) {
            throw new OwnerIsPermanentException();
        }
        members.changeRole(organizationId, userId, role);
    }

    @Override
    @Transactional
    public void removeMember(UUID organizationId, UUID userId) {
        Membership current = members.find(userId, organizationId).orElseThrow(MemberNotFoundException::new);
        if (current.role() == OrganizationRole.OWNER) {
            throw new OwnerIsPermanentException();
        }
        members.remove(organizationId, userId);
    }

    @Override
    @Transactional(readOnly = true)
    public String nameOf(UUID organizationId) {
        return load(organizationId).name();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> contactPhoneOf(UUID organizationId) {
        return organizations.contactPhone(organizationId);
    }

    /**
     * @param phone empty clears it
     * @return the phone as saved, or null
     */
    @Transactional
    public String changeContactPhone(UUID organizationId, String phone) {
        load(organizationId);
        String normalized = ContactPhone.normalize(phone);
        organizations.changeContactPhone(organizationId, normalized);
        return normalized;
    }

    @Override
    @Transactional(readOnly = true)
    public Brand brandOf(UUID organizationId) {
        BrandRow row = organizations.brand(organizationId);
        return new Brand(row.color(),
                row.logoKey() == null ? null : storage.downloadLink(row.logoKey(), LOGO_LINK_TTL));
    }

    /**
     * @param color empty goes back to the platform's blue
     */
    @Transactional
    public Brand changeBrandColor(UUID organizationId, String color) {
        load(organizationId);
        organizations.changeBrandColor(organizationId, BrandColor.normalize(color));
        return brandOf(organizationId);
    }

    /**
     * Replaces the logo. Each upload gets a new key, so no browser keeps showing the previous one.
     */
    @Transactional
    public Brand changeLogo(UUID organizationId, String contentType, byte[] content) {
        load(organizationId);
        if (content == null || content.length == 0 || content.length > MAX_LOGO_BYTES) {
            throw new InvalidSettingsException("The logo must be an image of up to %d KB"
                    .formatted(MAX_LOGO_BYTES / 1024));
        }
        String detected = ImageTypes.detect(content);
        if (detected == null || (contentType != null && !contentType.startsWith(detected))) {
            throw new InvalidSettingsException("The logo must be a PNG, JPEG or WebP image");
        }
        String key = "%s/brand/logo-%s.%s".formatted(organizationId, Ids.newId(), ImageTypes.extension(detected));
        // Stored first: the row never points to a file that is not there
        storage.put(key, content, detected);
        organizations.changeLogoKey(organizationId, key);
        return brandOf(organizationId);
    }

    @Transactional
    public Brand removeLogo(UUID organizationId) {
        load(organizationId);
        organizations.changeLogoKey(organizationId, null);
        return brandOf(organizationId);
    }

    /**
     * @return the name as saved
     */
    @Transactional
    public String rename(UUID organizationId, String name) {
        Organization renamed = load(organizationId).renamed(name);
        organizations.rename(organizationId, renamed.name());
        return renamed.name();
    }

    private Organization load(UUID organizationId) {
        return organizations.findById(organizationId).orElseThrow(OrganizationNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public OperatingSettings operatingSettings(UUID organizationId) {
        OrganizationSettings current = settings.find(organizationId).orElseThrow(OrganizationNotFoundException::new);
        return new OperatingSettings(current.timeZone(), current.currency().getCurrencyCode(), current.locale(),
                current.capacityDimensions().stream().map(Enum::name).toList(),
                current.capacityDimensions().stream().map(CapacityDimension::baseUnit).toList(),
                current.costPerKmCents(), current.costPerHourCents(), current.vehicleFixedCostCents(),
                current.windowToleranceMinutes(), current.geofenceRadiusMeters(), current.requirePhoto(),
                current.requireSignature(), current.cashOnDelivery(), current.locationRetentionDays());
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> allIds() {
        return organizations.allIds();
    }
}
