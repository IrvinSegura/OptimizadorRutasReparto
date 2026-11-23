package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RouteStarted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCancelled;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCompleted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopFailed;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopReassigned;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopSkipped;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest;
import com.irvinsegura.routeplanner.notifications.domain.model.Notice;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeChannel;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeKind;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTemplate;
import com.irvinsegura.routeplanner.notifications.domain.model.NoticeTexts;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationSettings;
import com.irvinsegura.routeplanner.notifications.domain.model.Recipients;
import com.irvinsegura.routeplanner.notifications.domain.model.TrackingLink;
import com.irvinsegura.routeplanner.notifications.domain.port.CustomerFeedbackRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationLinks;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationRepository;
import com.irvinsegura.routeplanner.notifications.domain.port.NotificationSettingsRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import com.irvinsegura.routeplanner.tracking.EtaShifted;
import com.irvinsegura.routeplanner.tracking.TrackingQueries;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides what a change on a route tells customers, and queues it: every open stop hears when the route starts, the
 * stop the truck heads to next hears it is next, a stop whose time moved a lot hears the new one, and a closed stop
 * hears how it went, each in the customer's language. Each notice is queued once per stop, kind and channel, so a
 * repeated event sends nothing new. The organization must be bound.
 */
@Service
public class CustomerNoticeService {

    private final DispatchQueries dispatch;
    private final CustomerQueries customers;
    private final TrackingQueries tracking;
    private final Organizations organizations;
    private final NotificationRepository notices;
    private final NotificationSettingsRepository settings;
    private final CustomerFeedbackRepository feedback;
    private final NotificationLinks links;
    private final Clock clock;

    CustomerNoticeService(DispatchQueries dispatch, CustomerQueries customers, TrackingQueries tracking,
            Organizations organizations, NotificationRepository notices, NotificationSettingsRepository settings,
            CustomerFeedbackRepository feedback, NotificationLinks links, Clock clock) {
        this.dispatch = dispatch;
        this.customers = customers;
        this.tracking = tracking;
        this.organizations = organizations;
        this.notices = notices;
        this.settings = settings;
        this.feedback = feedback;
        this.links = links;
        this.clock = clock;
    }

    /**
     * @param reason FAILED: the failure code; OFFICE_REPLY: the answer
     * @param referenceId OFFICE_REPLY: the request answered, so each answer goes out once
     */
    private record Target(TrackedStop stop, NoticeKind kind, String reason, UUID referenceId) {

        Target(TrackedStop stop, NoticeKind kind, String reason) {
            this(stop, kind, reason, NotificationRepository.NO_REFERENCE);
        }
    }

    /**
     * Everything the notices of one change share.
     */
    private record Context(UUID organizationId, String organizationName, ZoneId zone, Instant now,
            Map<NoticeTemplate.Key, NoticeTemplate> templates, NotificationSettings settings, boolean whatsapp,
            TrackedRoute route, Map<UUID, Instant> etas, Map<UUID, LocationDetails> locations) {

        NoticeTemplate template(NoticeKind kind, String language) {
            return templates.getOrDefault(new NoticeTemplate.Key(kind, language),
                    NoticeTemplate.defaults(kind, language));
        }

        /** What the stop's customer reads; Spanish for a stop with no customer on file. */
        String language(TrackedStop stop) {
            LocationDetails location = stop.locationId() == null ? null : locations.get(stop.locationId());
            return location == null || location.language() == null ? NoticeTemplate.DEFAULT_LANGUAGE
                    : location.language();
        }
    }

    /**
     * @return how many notices were queued
     */
    @Transactional
    public int queueFor(DispatchEvent event) {
        UUID organizationId = TenantContext.requireOrganizationId();
        ZoneId zone = organizations.operatingSettings(organizationId).timeZone();
        Instant now = clock.instant();
        // Events of past days (replayed after a long outage) are old news for the customer
        if (event.serviceDate().isBefore(LocalDate.ofInstant(now, zone))) {
            return 0;
        }
        Optional<TrackedRoute> found = dispatch.route(event.routeId());
        if (found.isEmpty()) {
            return 0;
        }
        TrackedRoute route = found.get();
        return queue(organizationId, zone, now, route, targets(event, route)).size();
    }

    /**
     * Tells a customer the delivery's new time when the estimate moved far from the one they heard. The stop the truck
     * heads to now hears it is next instead, and a stop already reached or closed hears nothing.
     *
     * @return how many notices were queued
     */
    @Transactional
    public int queueEtaChange(EtaShifted shift) {
        UUID organizationId = TenantContext.requireOrganizationId();
        ZoneId zone = organizations.operatingSettings(organizationId).timeZone();
        Instant now = clock.instant();
        if (shift.serviceDate().isBefore(LocalDate.ofInstant(now, zone))) {
            return 0;
        }
        Optional<TrackedRoute> found = dispatch.route(shift.routeId());
        if (found.isEmpty() || !"STARTED".equals(found.get().status())) {
            return 0;
        }
        TrackedRoute route = found.get();
        Optional<UUID> next = nextStop(route).map(TrackedStop::id);
        return stop(route, shift.stopId())
                .filter(stop -> stop.open() && stop.arrivedAt() == null)
                .filter(stop -> next.filter(stop.id()::equals).isEmpty())
                .map(stop -> queue(organizationId, zone, now, route,
                        List.of(new Target(stop, NoticeKind.ETA_CHANGED, null))).size())
                .orElse(0);
    }

    /**
     * Sends the office's answer to what the customer asked, on the channels the customer has. It goes out even after
     * the delivery's day: a problem is often reported then.
     *
     * @return the channels it was queued on; empty when the customer has none, or it was queued before
     */
    @Transactional
    public List<NoticeChannel> queueReply(CustomerRequest request) {
        UUID organizationId = TenantContext.requireOrganizationId();
        ZoneId zone = organizations.operatingSettings(organizationId).timeZone();
        Optional<TrackedRoute> route = dispatch.route(request.routeId());
        Optional<TrackedStop> stop = route.flatMap(found -> stop(found, request.stopId()));
        if (stop.isEmpty() || !request.replied()) {
            return List.of();
        }
        return queue(organizationId, zone, clock.instant(), route.get(),
                List.of(new Target(stop.get(), NoticeKind.OFFICE_REPLY, request.reply(), request.id())));
    }

    private List<NoticeChannel> queue(UUID organizationId, ZoneId zone, Instant now, TrackedRoute route,
            List<Target> targets) {
        if (targets.isEmpty()) {
            return List.of();
        }
        List<UUID> locationIds = targets.stream().map(target -> target.stop().locationId())
                .filter(Objects::nonNull).distinct().toList();
        Context context = new Context(organizationId, organizations.nameOf(organizationId), zone, now,
                settings.templates(), settings.settings().orElseGet(NotificationSettings::defaults),
                settings.whatsappChannel().map(channel -> channel.enabled()).orElse(false), route,
                tracking.etas(route.id()), locationIds.isEmpty() ? Map.of() : customers.locations(locationIds));
        List<NoticeChannel> queued = new ArrayList<>();
        for (Target target : targets) {
            queued.addAll(queue(context, target));
        }
        return queued;
    }

    private List<Target> targets(DispatchEvent event, TrackedRoute route) {
        List<Target> targets = new ArrayList<>();
        switch (event) {
            case RouteStarted e -> route.stops().stream()
                    .filter(TrackedStop::open)
                    .forEach(stop -> targets.add(new Target(stop, NoticeKind.ROUTE_STARTED, null)));
            case StopCompleted e -> stop(route, e.stopId())
                    .ifPresent(stop -> targets.add(new Target(stop, NoticeKind.DELIVERED, null)));
            case StopFailed e -> stop(route, e.stopId())
                    .ifPresent(stop -> targets.add(new Target(stop, NoticeKind.FAILED, e.reason())));
            default -> {
            }
        }
        boolean nextMayChange = event instanceof RouteStarted || event instanceof StopCompleted
                || event instanceof StopFailed || event instanceof StopSkipped || event instanceof StopCancelled
                || event instanceof StopReassigned;
        if (nextMayChange && "STARTED".equals(route.status())) {
            nextStop(route).ifPresent(next -> {
                // The first customer of the day hears once that the truck is coming, not twice
                targets.removeIf(target -> target.stop().id().equals(next.id())
                        && target.kind() == NoticeKind.ROUTE_STARTED);
                targets.add(new Target(next, NoticeKind.NEXT_STOP, null));
            });
        }
        return targets;
    }

    /**
     * Where the truck heads now: the first stop still to visit in the route's order, leaving the ones the driver put
     * off for later. A stop the driver is already at heard it was next before.
     */
    public static Optional<TrackedStop> nextStop(TrackedRoute route) {
        List<TrackedStop> open = route.stops().stream().filter(TrackedStop::open).toList();
        Optional<TrackedStop> next = open.stream().filter(stop -> !"SKIPPED".equals(stop.status())).findFirst()
                .or(() -> open.stream().findFirst());
        return next.filter(stop -> !"ARRIVED".equals(stop.status()));
    }

    private static Optional<TrackedStop> stop(TrackedRoute route, UUID stopId) {
        return route.stops().stream().filter(stop -> stop.id().equals(stopId)).findFirst();
    }

    private List<NoticeChannel> queue(Context context, Target target) {
        String language = context.language(target.stop());
        NoticeTemplate template = context.template(target.kind(), language);
        if (!template.enabled()) {
            return List.of();
        }
        TrackedStop stop = target.stop();
        Optional<String> number = context.whatsapp() ? Recipients.whatsappNumber(stop.phone()) : Optional.empty();
        LocationDetails location = stop.locationId() == null ? null : context.locations().get(stop.locationId());
        // A customer who unsubscribed from the email keeps the link, just not the emails
        Optional<String> email = context.settings().emailEnabled() && location != null
                && !feedback.optedOut(stop.locationId(), "EMAIL")
                ? Recipients.email(location.email()) : Optional.empty();
        if (number.isEmpty() && email.isEmpty()) {
            return List.of();
        }
        Map<String, String> values = values(context, target, language);
        List<NoticeChannel> queued = new ArrayList<>();
        if (number.isPresent()) {
            List<String> parameters = target.kind().parameters().stream()
                    .map(name -> values.getOrDefault(name, ""))
                    .toList();
            String body = "Plantilla " + template.whatsappTemplate() + ": " + String.join(" · ", parameters);
            if (notices.queueIfAbsent(Notice.queue(Ids.newId(), stop.id(), context.route().id(),
                    context.route().serviceDate(), target.kind(), NoticeChannel.WHATSAPP, number.get(), null, body,
                    template.whatsappTemplate(), template.whatsappLanguage(), parameters, context.now()),
                    target.referenceId())) {
                queued.add(NoticeChannel.WHATSAPP);
            }
        }
        if (email.isPresent()) {
            if (notices.queueIfAbsent(Notice.queue(Ids.newId(), stop.id(), context.route().id(),
                    context.route().serviceDate(), target.kind(), NoticeChannel.EMAIL, email.get(),
                    template.renderSubject(values), template.renderBody(values), null, null, List.of(),
                    context.now()), target.referenceId())) {
                queued.add(NoticeChannel.EMAIL);
            }
        }
        return queued;
    }

    private Map<String, String> values(Context context, Target target, String language) {
        TrackedRoute route = context.route();
        TrackedStop stop = target.stop();
        Map<String, String> values = new LinkedHashMap<>();
        values.put("cliente", stop.customerName());
        values.put("empresa", context.organizationName());
        values.put("chofer", Objects.requireNonNullElse(NoticeTexts.firstName(route.driverName()), ""));
        values.put("pedidos", NoticeTexts.orders(stop.orderRefs(), context.organizationName(), language));
        values.put("motivo", target.kind() != NoticeKind.FAILED || target.reason() == null ? ""
                : NoticeTexts.failureReason(target.reason(), language));
        // A WhatsApp variable is one line
        values.put("respuesta", target.kind() != NoticeKind.OFFICE_REPLY ? ""
                : target.reason().replaceAll("\\s+", " ").strip());
        Instant estimate = estimate(context, stop);
        values.put("hora", estimate == null ? ""
                : target.kind() == NoticeKind.ROUTE_STARTED || target.kind() == NoticeKind.ETA_CHANGED
                ? NoticeTexts.range(estimate, context.zone(), language)
                : NoticeTexts.around(estimate, context.zone()));
        values.put("enlace", target.kind() == NoticeKind.FAILED ? "" : links.trackingUrl(link(context, stop).token()));
        return values;
    }

    /**
     * The tracking estimate when there is one; until the truck's first positions arrive, the planned time moved by
     * how late the route started.
     */
    private static Instant estimate(Context context, TrackedStop stop) {
        Instant eta = context.etas().get(stop.id());
        if (eta != null) {
            return eta;
        }
        if (stop.plannedArrival() == null) {
            return null;
        }
        TrackedRoute route = context.route();
        Duration delay = route.startedAt() != null && route.plannedStart() != null
                && route.startedAt().isAfter(route.plannedStart())
                ? Duration.between(route.plannedStart(), route.startedAt()) : Duration.ZERO;
        return stop.plannedArrival().plus(delay);
    }

    private TrackingLink link(Context context, TrackedStop stop) {
        return feedback.linkOfStop(stop.id()).orElseGet(() -> feedback.saveLinkIfAbsent(new TrackingLink(
                context.organizationId(), stop.id(), context.route().id(), SecretTokens.generate(),
                TrackingLink.expiryFor(context.route().serviceDate(), context.zone()))));
    }
}
