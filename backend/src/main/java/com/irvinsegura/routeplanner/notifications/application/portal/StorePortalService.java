package com.irvinsegura.routeplanner.notifications.application.portal;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.LocationVisit;
import com.irvinsegura.routeplanner.notifications.StoreNotices;
import com.irvinsegura.routeplanner.notifications.StoreOrders;
import com.irvinsegura.routeplanner.notifications.StoreOrders.StoreOffer;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTexts;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.StoreLinkNotFoundException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.Recipients;
import com.irvinsegura.routeplanner.notifications.domain.model.StoreLink;
import com.irvinsegura.routeplanner.notifications.domain.model.TrackingLink;
import com.irvinsegura.routeplanner.notifications.domain.model.WhatsAppChannel;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationLinks;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.StoreLinkRepository;
import com.irvinsegura.routeplanner.organizations.Brand;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The store's own page, opened from the suggested-order notice or a link the office shares: the suggested order to
 * confirm, change or skip, what is coming and what came lately (each delivery opens its tracking page, with the
 * receipt), and the deliveries a problem can be reported on. Public: the token in the link is the only credential,
 * nothing answers differently for a link that never existed and one that expired, and the page shows that place
 * only.
 */
@Service
public class StorePortalService implements StoreNotices {

    // Delivery links last a month after their day, so older deliveries could not be opened anyway
    private static final Period HISTORY = Period.ofDays(TrackingLink.DAYS_OPEN_AFTER);
    private static final Period AHEAD = Period.ofDays(14);
    private static final int MAX_DELIVERIES = 20;

    private final StoreLinkRepository storeLinks;
    private final CustomerFeedbackRepository feedback;
    private final NotificationRepository notices;
    private final NotificationSettingsRepository settings;
    private final CustomerQueries customers;
    private final DispatchQueries dispatch;
    private final ObjectProvider<StoreOrders> storeOrders;
    private final Organizations organizations;
    private final NotificationLinks links;
    private final TransactionTemplate transactions;
    private final Clock clock;

    StorePortalService(StoreLinkRepository storeLinks, CustomerFeedbackRepository feedback,
            NotificationRepository notices, NotificationSettingsRepository settings, CustomerQueries customers,
            DispatchQueries dispatch, ObjectProvider<StoreOrders> storeOrders, Organizations organizations, NotificationLinks links,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.storeLinks = storeLinks;
        this.feedback = feedback;
        this.notices = notices;
        this.settings = settings;
        this.customers = customers;
        this.dispatch = dispatch;
        this.storeOrders = storeOrders;
        this.organizations = organizations;
        this.links = links;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    @Override
    public int queueSuggestedOrder(UUID offerId, UUID locationId, List<Long> quantities, Instant respondBy) {
        return transactions.execute(status -> {
            LocationDetails place = customers.locations(List.of(locationId)).get(locationId);
            if (place == null) {
                return 0;
            }
            String language = place.language() == null ? NoticeTemplate.DEFAULT_LANGUAGE : place.language();
            NoticeTemplate template = settings.templates()
                    .getOrDefault(new NoticeTemplate.Key(NoticeKind.SUGGESTED_ORDER, language),
                            NoticeTemplate.defaults(NoticeKind.SUGGESTED_ORDER, language));
            if (!template.enabled()) {
                return 0;
            }
            NotificationSettings current = settings.settings().orElseGet(NotificationSettings::defaults);
            boolean whatsapp = settings.whatsappChannel().map(WhatsAppChannel::enabled).orElse(false);
            Optional<String> number = whatsapp ? Recipients.whatsappNumber(place.phone()) : Optional.empty();
            Optional<String> email = current.emailEnabled() && !feedback.optedOut(place.locationId(), "EMAIL")
                    ? Recipients.email(place.email()) : Optional.empty();
            if (number.isEmpty() && email.isEmpty()) {
                return 0;
            }
            UUID organizationId = TenantContext.requireOrganizationId();
            OperatingSettings operating = organizations.operatingSettings(organizationId);
            Instant now = clock.instant();
            StoreLink link = linkOf(place.locationId(), now);
            Map<String, String> values = new HashMap<>();
            values.put("cliente", place.customerName());
            values.put("empresa", organizations.nameOf(organizationId));
            values.put("cantidades", NoticeTexts.quantities(operating.capacityDimensions(), quantities,
                    language));
            values.put("hora", NoticeTexts.clock(respondBy, operating.timeZone()));
            values.put("enlace", links.storeUrl(link.token()));
            // The notice belongs to the offer: its id stands for the stop and the route, so it is sent once
            LocalDate sentOn = LocalDate.ofInstant(now, operating.timeZone());
            int queued = 0;
            if (number.isPresent()) {
                List<String> parameters = NoticeKind.SUGGESTED_ORDER.parameters().stream()
                        .map(name -> values.getOrDefault(name, ""))
                        .toList();
                String body = "Plantilla " + template.whatsappTemplate() + ": " + String.join(" · ", parameters);
                queued += notices.queueIfAbsent(Notice.queue(Ids.newId(), offerId, offerId, sentOn,
                        NoticeKind.SUGGESTED_ORDER, NoticeChannel.WHATSAPP, number.get(), null, body,
                        template.whatsappTemplate(), template.whatsappLanguage(), parameters, now),
                        NotificationRepository.NO_REFERENCE) ? 1 : 0;
            }
            if (email.isPresent()) {
                queued += notices.queueIfAbsent(Notice.queue(Ids.newId(), offerId, offerId, sentOn,
                        NoticeKind.SUGGESTED_ORDER, NoticeChannel.EMAIL, email.get(), template.renderSubject(values),
                        template.renderBody(values), null, null, List.of(), now),
                        NotificationRepository.NO_REFERENCE) ? 1 : 0;
            }
            return queued;
        });
    }

    /**
     * The store's link for the office to share, e.g. with a store that does not get suggested orders. The
     * organization must be bound.
     */
    public SharedLink shareLink(UUID locationId) {
        return transactions.execute(status -> {
            if (customers.activeLocations(List.of(locationId)).isEmpty()) {
                throw new StoreLinkNotFoundException();
            }
            StoreLink link = linkOf(locationId, clock.instant());
            return new SharedLink(links.storeUrl(link.token()), link.expiresAt());
        });
    }

    /**
     * Ends the store's link at once, e.g. when it was forwarded to someone who should not have it. Its next notice or
     * share carries a new one. The organization must be bound.
     */
    public void revokeLink(UUID locationId) {
        transactions.executeWithoutResult(status -> {
            if (!storeLinks.revoke(locationId)) {
                throw new StoreLinkNotFoundException();
            }
        });
    }

    public StoreView view(String token) {
        return inStore(token, link -> view(link.organizationId(), link.locationId()));
    }

    public StoreOffer confirm(String token, UUID offerId, List<Long> quantities) {
        return inStore(token, link -> orders().confirm(link.locationId(), offerId, quantities));
    }

    public StoreOffer decline(String token, UUID offerId) {
        return inStore(token, link -> orders().decline(link.locationId(), offerId));
    }

    private <T> T inStore(String token, java.util.function.Function<StoreLink, T> action) {
        if (token == null || token.length() < 20 || token.length() > 100) {
            throw new StoreLinkNotFoundException();
        }
        UUID organizationId = storeLinks.organizationOfToken(token).orElseThrow(StoreLinkNotFoundException::new);
        return TenantContext.callAs(organizationId, () -> {
            // A place the office deactivated no longer has a page, whatever its link says
            StoreLink link = transactions.execute(status -> storeLinks.linkOfToken(token)
                    .filter(found -> !found.expired(clock.instant()))
                    .filter(found -> !customers.activeLocations(List.of(found.locationId())).isEmpty())
                    .orElseThrow(StoreLinkNotFoundException::new));
            return action.apply(link);
        });
    }

    private StoreView view(UUID organizationId, UUID locationId) {
        return transactions.execute(status -> {
            LocationDetails place = customers.locations(List.of(locationId)).get(locationId);
            if (place == null) {
                throw new StoreLinkNotFoundException();
            }
            OperatingSettings operating = organizations.operatingSettings(organizationId);
            ZoneId zone = operating.timeZone();
            Instant now = clock.instant();
            LocalDate today = LocalDate.ofInstant(now, zone);
            Brand brand = organizations.brandOf(organizationId);
            return new StoreView(organizations.nameOf(organizationId), brand.color(), brand.logoUrl(),
                    organizations.contactPhoneOf(organizationId).orElse(null), place.customerName(), place.label(),
                    place.address(), zone.getId(), operating.capacityDimensions(),
                    orders().currentOffer(locationId).orElse(null), deliveries(place, today, zone, now));
        });
    }

    // Each delivery opens its own tracking page, so it gets its link even if no notice created one
    private List<StoreDelivery> deliveries(LocationDetails place, LocalDate today, ZoneId zone, Instant now) {
        List<LocationVisit> visits = dispatch.visitsTo(place.locationId(), today.minus(HISTORY), today.plus(AHEAD),
                MAX_DELIVERIES);
        Map<UUID, TrackingLink> existing = new HashMap<>();
        feedback.linksOfStops(visits.stream().map(LocationVisit::stopId).toList())
                .forEach(link -> existing.put(link.stopId(), link));
        List<StoreDelivery> deliveries = new ArrayList<>();
        for (LocationVisit visit : visits) {
            TrackingLink link = existing.get(visit.stopId());
            if (link == null) {
                link = feedback.saveLinkIfAbsent(new TrackingLink(TenantContext.requireOrganizationId(),
                        visit.stopId(), visit.routeId(), SecretTokens.generate(),
                        TrackingLink.expiryFor(visit.serviceDate(), zone)));
            }
            if (link.expired(now)) {
                continue;
            }
            boolean done = "DELIVERED".equals(visit.status()) || "PARTIALLY_DELIVERED".equals(visit.status());
            deliveries.add(new StoreDelivery(link.token(), visit.serviceDate(), visit.status(),
                    visit.completedAt() != null ? visit.completedAt() : visit.plannedArrival(), visit.orderRefs(),
                    done));
        }
        return deliveries;
    }

    // Implemented by the module that takes orders, which depends on this one
    private StoreOrders orders() {
        return storeOrders.getObject();
    }

    private StoreLink linkOf(UUID locationId, Instant now) {
        return storeLinks.saveOrExtend(locationId, SecretTokens.generate(), now.plus(StoreLink.VALID_FOR));
    }

    /**
     * @param dimensions the capacity dimensions, in the order of the offer's quantities
     * @param offer the latest suggested order whose day has not passed; null when there is none
     * @param deliveries upcoming and recent deliveries, latest first
     */
    public record StoreView(String organizationName, String brandColor, URI logoUrl, String contactPhone,
            String customerName, String label, String address, String timeZone, List<String> dimensions,
            StoreOffer offer, List<StoreDelivery> deliveries) {
    }

    /**
     * @param token opens the delivery's tracking page, with its receipt
     * @param status as on the tracking page
     * @param time when it ended once done, the planned arrival while it is to come
     * @param canReport whether a problem with what was delivered can be reported
     */
    public record StoreDelivery(String token, LocalDate serviceDate, String status, Instant time,
            List<String> orderRefs, boolean canReport) {

        public StoreDelivery {
            orderRefs = List.copyOf(orderRefs);
        }
    }

    public record SharedLink(String url, Instant expiresAt) {
    }
}
