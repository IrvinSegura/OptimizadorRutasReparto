package com.irvinsegura.routeplanner.notifications.application.portal;

import com.irvinsegura.routeplanner.notifications.application.CustomerNoticeService;
import com.irvinsegura.routeplanner.notifications.application.DispatcherNotices;
import com.irvinsegura.routeplanner.dispatch.CustomerNotes;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.DeliveryReceipt;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.LocationVisit;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicOrder;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicQuantity;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicRating;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicRequest;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicReceipt;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicStopView;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicVehicle;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.PublicVisit;
import com.irvinsegura.routeplanner.notifications.application.portal.PortalViews.ResolvedLink;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.DeliveryRating;
import com.irvinsegura.routeplanner.notifications.domain.model.DispatchAlert;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTexts;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.AlreadyRatedException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.RatingNotOpenException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.RequestNotOpenException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.TooManyRequestsException;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.TrackingLinkNotFoundException;
import com.irvinsegura.routeplanner.notifications.domain.model.TrackingLink;
import com.irvinsegura.routeplanner.notifications.domain.port.AlertRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.organizations.Brand;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.TrackingQueries;
import com.irvinsegura.routeplanner.tracking.TrackingQueries.VehicleFix;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The page a customer opens from a notice. Public: the token in the link is the only credential, so nothing here
 * answers differently for a link that never existed and one that expired, and the page shows the customer's own stop
 * only. The truck appears on the map only while it is coming to this customer.
 */
@Service
public class PublicTrackingService {

    private static final Set<String> DONE = Set.of("DELIVERED", "PARTIALLY_DELIVERED");
    // A position older than this says little about where the truck is now
    private static final Duration FRESH_POSITION = Duration.ofMinutes(10);
    // Links last a month after the delivery, so older visits could not be opened anyway
    private static final Period HISTORY = Period.ofDays(35);
    private static final Period AHEAD = Period.ofDays(14);
    private static final int MAX_VISITS = 10;

    private final CustomerFeedbackRepository feedback;
    private final AlertRepository alerts;
    private final DispatcherNotices dispatchers;
    private final DispatchQueries dispatch;
    private final CustomerNotes notes;
    private final TrackingQueries tracking;
    private final Organizations organizations;
    private final TransactionTemplate transactions;
    private final Clock clock;

    PublicTrackingService(CustomerFeedbackRepository feedback, AlertRepository alerts,
            DispatcherNotices dispatchers, DispatchQueries dispatch, CustomerNotes notes, TrackingQueries tracking,
            Organizations organizations,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.feedback = feedback;
        this.alerts = alerts;
        this.dispatchers = dispatchers;
        this.dispatch = dispatch;
        this.notes = notes;
        this.tracking = tracking;
        this.organizations = organizations;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * The organization, stop and current route of a link, for the page's live updates.
     */
    public ResolvedLink resolve(String token) {
        UUID organizationId = organizationOf(token);
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            TrackingLink link = link(token);
            TrackedRoute route = dispatch.routeOfStop(link.stopId()).orElseThrow(TrackingLinkNotFoundException::new);
            return new ResolvedLink(organizationId, link.stopId(), route.id());
        }));
    }

    public PublicStopView view(String token) {
        UUID organizationId = organizationOf(token);
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            TrackingLink link = link(token);
            TrackedRoute route = dispatch.routeOfStop(link.stopId()).orElseThrow(TrackingLinkNotFoundException::new);
            TrackedStop stop = route.stops().stream().filter(candidate -> candidate.id().equals(link.stopId()))
                    .findFirst()
                    // Cancelled stops are no longer part of the route; the link still tells the customer it was
                    // cancelled instead of claiming it does not exist
                    .or(() -> dispatch.cancelledStop(link.stopId()))
                    .orElseThrow(TrackingLinkNotFoundException::new);
            return view(organizationId, route, stop);
        }));
    }

    public PublicRating rate(String token, int score, String comment) {
        UUID organizationId = organizationOf(token);
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            TrackingLink link = link(token);
            TrackedRoute route = dispatch.routeOfStop(link.stopId()).orElseThrow(TrackingLinkNotFoundException::new);
            TrackedStop stop = route.stops().stream().filter(candidate -> candidate.id().equals(link.stopId()))
                    .findFirst().orElseThrow(TrackingLinkNotFoundException::new);
            if (!DONE.contains(stop.status())) {
                throw new RatingNotOpenException();
            }
            DeliveryRating rating = new DeliveryRating(stop.id(), route.id(), route.serviceDate(), score, comment,
                    clock.instant());
            if (!feedback.rate(rating)) {
                throw new AlreadyRatedException();
            }
            return new PublicRating(rating.score(), rating.comment(), rating.createdAt());
        }));
    }

    /**
     * What the customer asks: they will not be there, another day or how to deliver (before the delivery), or a
     * problem with what they received (after it). The dispatchers get an alert; what the driver should know also
     * reaches the stop as a note.
     */
    public PublicRequest request(String token, CustomerRequest.Kind kind, String message, LocalDate preferredDate) {
        UUID organizationId = organizationOf(token);
        return TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            TrackingLink link = link(token);
            TrackedRoute route = dispatch.routeOfStop(link.stopId()).orElseThrow(TrackingLinkNotFoundException::new);
            TrackedStop stop = route.stops().stream().filter(candidate -> candidate.id().equals(link.stopId()))
                    .findFirst().orElseThrow(TrackingLinkNotFoundException::new);
            if (kind != null && kind.afterDelivery() && !DONE.contains(stop.status())) {
                throw new RequestNotOpenException("A problem can be reported once the delivery is done");
            }
            // After a failed delivery the customer can still ask for another day; nothing else makes sense then
            boolean rescheduleFailed = kind == CustomerRequest.Kind.RESCHEDULE && failed(stop);
            if (kind != null && !kind.afterDelivery() && !beforeDelivery(route, stop) && !rescheduleFailed) {
                throw new RequestNotOpenException("The delivery is already done or the truck is at the door");
            }
            if (feedback.requestsOf(stop.id()).size() >= CustomerRequest.MAX_PER_STOP) {
                throw new TooManyRequestsException();
            }
            Instant now = clock.instant();
            CustomerRequest request = new CustomerRequest(Ids.newId(), stop.id(), route.id(), route.serviceDate(),
                    stop.customerName(), kind, message, preferredDate, now);
            feedback.saveRequest(request);
            DispatchAlert alert = DispatchAlert.customerRequest(Ids.newId(), route.serviceDate(), route.id(),
                    stop.id(), route.vehicleName(), stop.customerName(), request.id(), request.kind().name(),
                    detail(request), now);
            // The delivery job sends it to the dispatcher's WhatsApp or email at its next round
            if (alerts.raiseIfAbsent(alert)) {
                dispatchers.queueFor(alert);
            }
            // Notes are what the driver reads at the stop, in the organization's language
            if (request.kind() == CustomerRequest.Kind.INSTRUCTIONS) {
                notes.addCustomerNote(stop.id(), "Indicación del cliente: " + request.message());
            } else if (request.kind() == CustomerRequest.Kind.NOT_AVAILABLE) {
                notes.addCustomerNote(stop.id(), "El cliente avisó que no habrá quien reciba"
                        + (request.message() == null ? "" : ": " + request.message()));
            }
            return PublicRequest.of(request);
        }));
    }

    /**
     * The customer no longer wants these emails; the tracking link keeps working.
     */
    public void unsubscribe(String token) {
        UUID organizationId = organizationOf(token);
        TenantContext.callAs(organizationId, () -> transactions.execute(status -> {
            TrackingLink link = link(token);
            TrackedRoute route = dispatch.routeOfStop(link.stopId()).orElseThrow(TrackingLinkNotFoundException::new);
            route.stops().stream().filter(candidate -> candidate.id().equals(link.stopId()))
                    .map(TrackedStop::locationId)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .ifPresent(location -> feedback.optOut(location, "EMAIL", clock.instant()));
            return null;
        }));
    }

    // Before the truck is at the door: once it arrived or the route ended there is nothing left to change
    private static boolean failed(TrackedStop stop) {
        return "FAILED".equals(stop.status());
    }

    private static boolean beforeDelivery(TrackedRoute route, TrackedStop stop) {
        return stop.open() && !"ARRIVED".equals(stop.status()) && !"COMPLETED".equals(route.status());
    }

    // The dispatcher reads it in the panel, in the organization's language
    private static String detail(CustomerRequest request) {
        String day = request.preferredDate() == null ? null
                : "Prefiere el " + request.preferredDate().format(
                        DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.forLanguageTag("es-MX")));
        if (day == null) {
            return request.message();
        }
        return request.message() == null ? day : day + ". " + request.message();
    }

    private PublicStopView view(UUID organizationId, TrackedRoute route, TrackedStop stop) {
        boolean started = "STARTED".equals(route.status());
        List<TrackedStop> open = route.stops().stream().filter(TrackedStop::open).toList();
        int stopsBefore = started && stop.open() ? (int) open.stream()
                .takeWhile(candidate -> !candidate.id().equals(stop.id()))
                .filter(candidate -> !"SKIPPED".equals(candidate.status()))
                .count() : 0;
        boolean next = started && CustomerNoticeService.nextStop(route).map(TrackedStop::id)
                .filter(stop.id()::equals).isPresent();
        Instant eta = stop.open() ? Optional.ofNullable(tracking.etas(route.id()).get(stop.id()))
                .orElse(stop.plannedArrival()) : null;
        Instant now = clock.instant();
        PublicVehicle vehicle = next || (started && "ARRIVED".equals(stop.status()))
                ? tracking.lastPosition(route.id())
                        .filter(fix -> fix.recordedAt().isAfter(now.minus(FRESH_POSITION)))
                        .map(PublicTrackingService::vehicle)
                        .orElse(null)
                : null;
        Optional<DeliveryRating> rating = feedback.ratingOf(stop.id());
        List<CustomerRequest> requests = feedback.requestsOf(stop.id());
        boolean roomForMore = requests.size() < CustomerRequest.MAX_PER_STOP;
        OperatingSettings settings = organizations.operatingSettings(organizationId);
        Brand brand = organizations.brandOf(organizationId);
        PublicReceipt receipt = DONE.contains(stop.status())
                ? dispatch.receiptOf(stop.id()).map(found -> receipt(found, settings)).orElse(null)
                : null;
        return new PublicStopView(organizations.nameOf(organizationId), stop.customerName(), stop.address(),
                stop.status(), route.status(), route.serviceDate(), settings.timeZone().getId(),
                stopsBefore, next, eta, stop.windows(), stop.arrivedAt(), stop.completedAt(), stop.point(), vehicle,
                NoticeTexts.firstName(route.driverName()), stop.orderRefs(),
                DONE.contains(stop.status()) && rating.isEmpty(),
                rating.map(given -> new PublicRating(given.score(), given.comment(), given.createdAt())).orElse(null),
                receipt, organizations.contactPhoneOf(organizationId).orElse(null),
                requests.stream().map(PublicRequest::of).toList(),
                roomForMore && beforeDelivery(route, stop), roomForMore && DONE.contains(stop.status()),
                stop.locationId() != null && feedback.optedOut(stop.locationId(), "EMAIL"),
                otherVisits(stop, settings, now), failed(stop) ? stop.failureReason() : null,
                roomForMore && failed(stop) && requests.stream()
                        .noneMatch(asked -> asked.kind() == CustomerRequest.Kind.RESCHEDULE),
                brand.color(), brand.logoUrl());
    }

    // The same place's other deliveries whose link still works: what is coming and what came lately
    private List<PublicVisit> otherVisits(TrackedStop stop, OperatingSettings settings, Instant now) {
        if (stop.locationId() == null) {
            return List.of();
        }
        LocalDate today = LocalDate.ofInstant(now, settings.timeZone());
        List<LocationVisit> visits = dispatch.visitsTo(stop.locationId(), today.minus(HISTORY), today.plus(AHEAD),
                MAX_VISITS + 1).stream().filter(visit -> !visit.stopId().equals(stop.id())).toList();
        Map<UUID, TrackingLink> links = new HashMap<>();
        feedback.linksOfStops(visits.stream().map(LocationVisit::stopId).toList()).stream()
                .filter(link -> !link.expired(now))
                .forEach(link -> links.put(link.stopId(), link));
        return visits.stream()
                .filter(visit -> links.containsKey(visit.stopId()))
                .limit(MAX_VISITS)
                .map(visit -> new PublicVisit(links.get(visit.stopId()).token(), visit.serviceDate(), visit.status(),
                        visit.completedAt() != null ? visit.completedAt() : visit.plannedArrival(),
                        visit.orderRefs()))
                .toList();
    }

    private static PublicReceipt receipt(DeliveryReceipt receipt, OperatingSettings settings) {
        List<String> dimensions = settings.capacityDimensions();
        List<PublicQuantity> quantities = new ArrayList<>();
        for (int i = 0; i < Math.min(dimensions.size(), receipt.delivery().size()); i++) {
            long value = receipt.delivery().get(i);
            if (value > 0) {
                quantities.add(new PublicQuantity(dimensions.get(i), value));
            }
        }
        List<PublicOrder> orders = receipt.orders().stream()
                .map(order -> new PublicOrder(order.orderRef(), order.outcome(), order.reason()))
                .toList();
        return new PublicReceipt(receipt.receivedBy(), receipt.recordedAt(), receipt.amountDueCents(),
                receipt.amountCollectedCents(), receipt.paymentMethod(),
                receipt.currency() == null ? settings.currency() : receipt.currency(), receipt.returnedContainers(),
                quantities, orders, receipt.signatureUrl(), receipt.photoUrls());
    }

    private static PublicVehicle vehicle(VehicleFix fix) {
        return new PublicVehicle(fix.point(), fix.heading(), fix.recordedAt());
    }

    private UUID organizationOf(String token) {
        if (token == null || token.length() < 20 || token.length() > 100) {
            throw new TrackingLinkNotFoundException();
        }
        return feedback.organizationOfToken(token).orElseThrow(TrackingLinkNotFoundException::new);
    }

    private TrackingLink link(String token) {
        return feedback.linkOfToken(token)
                .filter(link -> !link.expired(clock.instant()))
                .orElseThrow(TrackingLinkNotFoundException::new);
    }
}
