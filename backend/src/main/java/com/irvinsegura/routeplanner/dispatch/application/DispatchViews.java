package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.domain.model.Incident;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentMessage;
import com.irvinsegura.routeplanner.dispatch.domain.model.IncidentStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.MessageAuthor;
import com.irvinsegura.routeplanner.dispatch.domain.model.OrderOutcome;
import com.irvinsegura.routeplanner.dispatch.domain.model.PaymentMethod;
import com.irvinsegura.routeplanner.dispatch.domain.model.Proof;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopOrder;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.ThreadStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository.ChangeReceipt;
import com.irvinsegura.routeplanner.dispatch.domain.port.IncidentRepository.InboxIncident;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What the dispatch API answers, for the panel and the driver app. Money in cents, instants in UTC.
 */
public final class DispatchViews {

    private DispatchViews() {
    }

    /**
     * @param cashCollectedCents collected in cash at the stops, what the driver should hand in
     * @param outsideGeofence completed stops recorded far from the customer
     * @param onBreakSince when the driver paused, while the break lasts
     * @param breakSeconds time spent on breaks so far, the open one included
     * @param changedAt when the office last changed the route on the road (a stop added, moved, cancelled or a note);
     *     null if it never did
     * @param changesSeenAt when the driver last said they read the changes; older than {@code changedAt} while the latest
     *     one is unread
     */
    public record RouteSummary(
            UUID id,
            UUID scenarioId,
            LocalDate serviceDate,
            UUID vehicleId,
            String vehicleName,
            String plate,
            UUID driverId,
            String driverName,
            String depotName,
            String status,
            Instant plannedStart,
            Instant plannedEnd,
            long plannedDistanceMeters,
            Instant startedAt,
            Instant completedAt,
            int stopsTotal,
            int stopsDelivered,
            int stopsFailed,
            int stopsOpen,
            UUID nextStopId,
            String nextStopName,
            long cashCollectedCents,
            Long cashCountedCents,
            String currency,
            int openIncidents,
            int outsideGeofence,
            Instant onBreakSince,
            long breakSeconds,
            Instant changedAt,
            Instant changesSeenAt,
            int version) {

        static RouteSummary of(Route route, List<Stop> stops, Map<UUID, Proof> proofs, List<Incident> incidents,
                List<RouteBreak> breaks, ChangeReceipt receipt, Instant now) {
            List<Stop> active = stops.stream().filter(stop -> stop.status() != StopStatus.CANCELLED).toList();
            int delivered = (int) active.stream()
                    .filter(stop -> stop.status() == StopStatus.DELIVERED
                            || stop.status() == StopStatus.PARTIALLY_DELIVERED)
                    .count();
            int failed = (int) active.stream().filter(stop -> stop.status() == StopStatus.FAILED).count();
            Optional<Stop> next = nextStop(active);
            long cash = proofs.values().stream()
                    .filter(proof -> proof.paymentMethod() == PaymentMethod.CASH)
                    .mapToLong(Proof::amountCollectedCents)
                    .sum();
            int outside = (int) proofs.values().stream().filter(Proof::outsideGeofence).count();
            int open = (int) incidents.stream()
                    .filter(incident -> incident.status() == IncidentStatus.OPEN)
                    .count();
            return new RouteSummary(route.id(), route.scenarioId(), route.serviceDate(), route.vehicleId(),
                    route.vehicleName(), route.plate(), route.driverId(), route.driverName(), route.depotName(),
                    route.status().name(), route.plannedStart(), route.plannedEnd(), route.plannedDistanceMeters(),
                    route.startedAt(), route.completedAt(), active.size(), delivered, failed,
                    active.size() - delivered - failed, next.map(Stop::id).orElse(null),
                    next.map(Stop::customerName).orElse(null), cash, route.cashCountedCents(), route.currency(),
                    open, outside, breaks.stream().filter(RouteBreak::open).map(RouteBreak::startedAt).findFirst()
                            .orElse(null),
                    secondsOnBreak(breaks, now), receipt == null ? null : receipt.changedAt(),
                    receipt == null ? null : receipt.seenAt(), route.version());
        }
    }

    static long secondsOnBreak(List<RouteBreak> breaks, Instant now) {
        return breaks.stream()
                .mapToLong(pause -> Duration.between(pause.startedAt(),
                        pause.open() ? (now.isAfter(pause.startedAt()) ? now : pause.startedAt()) : pause.endedAt())
                        .toSeconds())
                .sum();
    }

    /**
     * A pause on the route; {@code endedAt} is null while it lasts.
     */
    public record BreakView(Instant startedAt, Instant endedAt) {

        static BreakView of(RouteBreak pause) {
            return new BreakView(pause.startedAt(), pause.endedAt());
        }
    }

    /**
     * The next stop to visit: the first pending or arrived one in order, else the first skipped one.
     */
    static Optional<Stop> nextStop(List<Stop> stops) {
        return stops.stream()
                .filter(stop -> stop.status() == StopStatus.PENDING || stop.status() == StopStatus.ARRIVED)
                .findFirst()
                .or(() -> stops.stream().filter(stop -> stop.status() == StopStatus.SKIPPED).findFirst());
    }

    public record RouteDetail(RouteSummary summary, GeoPoint depot, GeoPoint returnDepot, List<StopView> stops, List<IncidentView> incidents) {
    }

    public record OrderLine(UUID orderId, String orderRef, OrderOutcome outcome, String reason) {

        static OrderLine of(StopOrder order) {
            return new OrderLine(order.orderId(), order.orderRef(), order.outcome(), order.reason());
        }
    }

    /**
     * @param proof null until the stop is finished
     */
    public record StopView(
            UUID id,
            UUID routeId,
            int sequence,
            String customerName,
            String customerCode,
            String address,
            String phone,
            String accessNotes,
            GeoPoint point,
            List<TimeWindow> windows,
            int serviceSeconds,
            List<Long> delivery,
            List<Long> pickup,
            List<String> notes,
            long amountDueCents,
            Instant plannedArrival,
            Instant plannedDeparture,
            String status,
            Instant arrivedAt,
            Instant completedAt,
            String failureReason,
            String failureNotes,
            String cancelledReason,
            List<OrderLine> orders,
            ProofSummary proof,
            int version) {

        static StopView of(Stop stop, Proof proof) {
            return new StopView(stop.id(), stop.routeId(), stop.sequence(), stop.customerName(),
                    stop.snapshot().customerCode(), stop.snapshot().address(), stop.snapshot().phone(),
                    stop.snapshot().accessNotes(), stop.point(), stop.snapshot().windows(), stop.serviceSeconds(),
                    stop.snapshot().delivery(), stop.snapshot().pickup(), stop.snapshot().notes(),
                    stop.amountDueCents(), stop.plannedArrival(), stop.plannedDeparture(), stop.status().name(),
                    stop.arrivedAt(), stop.completedAt(),
                    stop.failureReason() == null ? null : stop.failureReason().name(), stop.failureNotes(),
                    stop.cancelledReason(), stop.orders().stream().map(OrderLine::of).toList(),
                    proof == null ? null : ProofSummary.of(proof), stop.version());
        }
    }

    public record ProofSummary(
            String receivedBy,
            int photos,
            boolean signed,
            int returnedContainers,
            long amountCollectedCents,
            String paymentMethod,
            Integer distanceToCustomerMeters,
            boolean outsideGeofence,
            Instant recordedAt,
            Instant reviewedAt) {

        static ProofSummary of(Proof proof) {
            return new ProofSummary(proof.receivedBy(), proof.photoFileIds().size(), proof.signatureFileId() != null,
                    proof.returnedContainers(), proof.amountCollectedCents(),
                    proof.paymentMethod() == null ? null : proof.paymentMethod().name(),
                    proof.distanceToCustomerMeters(), proof.outsideGeofence(), proof.recordedAt(),
                    proof.reviewedAt());
        }
    }

    /**
     * @param signatureUrl and {@code photoUrls} download without credentials for a few minutes
     */
    /** The stop that carries an order, inside its whole route. */
    /**
     * Where a pending order could go on the day's routes, best route first.
     *
     * @param dimensions the order of every quantity
     */
    public record InsertionOptions(UUID orderId, String orderRef, String customerName, List<String> dimensions,
            List<InsertionOption> options) {

        public InsertionOptions {
            dimensions = List.copyOf(dimensions);
            options = List.copyOf(options);
        }
    }

    /**
     * A route with the best place on it for the new stop and what that costs.
     *
     * @param position the place the new stop takes among the stops still ahead, from 1
     * @param afterCustomer the stop it comes right after; null when it goes first
     * @param newStopLateSeconds how late after its hours (and the tolerance) the new stop is reached
     * @param stopsMadeLate stops ahead that were on time and no longer are
     * @param capacity null when the vehicle's capacity is unknown
     * @param overShiftSeconds how much more the vehicle comes back after its shift ends
     * @param overWorkdaySeconds how much more the driver's workday passes its limit
     * @param missingSkills what the place needs that the vehicle lacks
     * @param feasible breaks no rule
     * @param recommended the best of the options
     */
    public record InsertionOption(
            UUID routeId,
            String vehicleName,
            String driverName,
            String routeStatus,
            int position,
            String afterCustomer,
            Instant arrivesAt,
            long addedSeconds,
            long addedMeters,
            long newStopLateSeconds,
            int stopsMadeLate,
            List<Long> peakLoad,
            List<Long> capacity,
            boolean overCapacity,
            long overShiftSeconds,
            long overWorkdaySeconds,
            List<String> missingSkills,
            boolean feasible,
            boolean recommended) {
    }

    public record OrderStop(UUID stopId, RouteDetail route) {
    }

    public record ProofView(UUID stopId, ProofSummary summary, GeoPoint point, URI signatureUrl, List<URI> photoUrls) {
    }

    public record IncidentView(
            UUID id,
            UUID routeId,
            UUID stopId,
            String kind,
            String description,
            int photos,
            GeoPoint point,
            String status,
            Instant reportedAt,
            Instant resolvedAt,
            String resolution,
            int messages,
            boolean awaitingOffice) {

        /**
         * @param thread its messages so far; the driver writing last means the office owes an answer
         */
        static IncidentView of(Incident incident, ThreadStatus thread) {
            return new IncidentView(incident.id(), incident.routeId(), incident.stopId(), incident.kind().name(),
                    incident.description(), incident.photoFileIds().size(), incident.point(),
                    incident.status().name(), incident.reportedAt(), incident.resolvedAt(), incident.resolution(),
                    thread.messages(), thread.lastAuthor() == MessageAuthor.DRIVER);
        }
    }

    /**
     * @param author OFFICE or DRIVER
     */
    public record IncidentMessageView(UUID id, String author, String body, Instant createdAt) {

        static IncidentMessageView of(IncidentMessage message) {
            return new IncidentMessageView(message.id(), message.author().name(), message.body(),
                    message.createdAt());
        }
    }

    /**
     * One conversation of the office's inbox: the incident, where it happened and the latest message.
     *
     * @param lastAuthor OFFICE or DRIVER; null while nobody wrote
     * @param lastAt when the thread last moved: its latest message, or the report itself
     * @param pending the office owes an answer: the driver wrote last, or an open incident nobody wrote about
     */
    public record IncidentInboxItem(IncidentView incident, LocalDate serviceDate, String vehicleName,
            String driverName, String customerName, String lastBody, String lastAuthor, Instant lastAt,
            boolean pending) {

        static IncidentInboxItem of(InboxIncident row, ThreadStatus thread) {
            IncidentView view = IncidentView.of(row.incident(), thread);
            boolean pending = view.awaitingOffice()
                    || (row.incident().status() == IncidentStatus.OPEN && thread.messages() == 0);
            return new IncidentInboxItem(view, row.serviceDate(), row.vehicleName(), row.driverName(),
                    row.customerName(), thread.lastBody(),
                    thread.lastAuthor() == null ? null : thread.lastAuthor().name(),
                    thread.lastAt() == null ? row.incident().reportedAt() : thread.lastAt(), pending);
        }
    }

    /**
     * An incident the driver reported today, with its whole thread.
     */
    public record DriverIncident(IncidentView incident, String customerName, List<IncidentMessageView> messages) {
    }

    /**
     * Everything the phone needs for the day, downloaded whole so the app works without signal.
     *
     * @param route null when the driver has no route that day
     */
    public record DriverDay(LocalDate serviceDate, DriverSettings settings, DriverRoute route) {
    }

    /**
     * The organization's rules the app enforces before saving an action offline, so the server rarely has to
     * reject one later.
     */
    public record DriverSettings(String timeZone, String currency, List<String> capacityDimensions,
            List<String> capacityUnits, boolean requirePhoto, boolean requireSignature, boolean cashOnDelivery,
            int geofenceRadiusMeters, String officePhone) {
    }

    public record DriverRoute(
            UUID id,
            String status,
            String vehicleName,
            String plate,
            String depotName,
            GeoPoint depot,
            String returnDepotName,
            GeoPoint returnDepot,
            Instant plannedStart,
            Instant plannedEnd,
            Instant startedAt,
            Instant completedAt,
            Integer odometerStartKm,
            Long cashCountedCents,
            int version,
            List<StopView> stops,
            List<BreakView> breaks) {
    }
}
