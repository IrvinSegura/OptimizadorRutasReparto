package com.irvinsegura.routeplanner.notifications.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent;
import com.irvinsegura.routeplanner.dispatch.DriverMessagePosted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RoutesCreated;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.IncidentMessagePosted;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopCancelled;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopNoteAdded;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopReassigned;
import com.irvinsegura.routeplanner.dispatch.DispatchEvent.StopsResequenced;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedStop;
import com.irvinsegura.routeplanner.notifications.domain.model.PushSubscription;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushMessage;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushResult;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushSender;
import com.irvinsegura.routeplanner.notifications.domain.port.DriverPush.PushSubscriptionRepository;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tells the driver's phone when the office changes the route, so they do not drive to a stop that is no longer
 * theirs: the phone shows it even locked or with the app closed. The app's own sync still brings the change; this
 * only makes the driver look.
 */
@Service
public class DriverPushService {

    private static final Locale SPANISH = Locale.forLanguageTag("es-MX");
    private static final int MAX_NOTE = 120;

    private final PushSubscriptionRepository subscriptions;
    private final PushSender sender;
    private final DispatchQueries dispatch;
    private final Organizations organizations;
    private final TransactionTemplate transactions;
    private final Clock clock;

    DriverPushService(PushSubscriptionRepository subscriptions, PushSender sender, DispatchQueries dispatch,
            Organizations organizations, PlatformTransactionManager transactionManager, Clock clock) {
        this.subscriptions = subscriptions;
        this.sender = sender;
        this.dispatch = dispatch;
        this.organizations = organizations;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** The key the phone subscribes with; empty when the platform has no push keys. */
    public Optional<String> publicKey() {
        return sender.publicKey();
    }

    /** The organization must be bound. */
    public void subscribe(UUID driverId, UUID deviceId, String endpoint, String p256dh, String auth) {
        PushSubscription subscription = new PushSubscription(deviceId, driverId, endpoint, p256dh, auth);
        transactions.executeWithoutResult(status -> subscriptions.save(subscription));
    }

    /** The organization must be bound. */
    public void unsubscribe(UUID deviceId) {
        transactions.executeWithoutResult(status -> subscriptions.delete(deviceId));
    }

    @Async
    @TransactionalEventListener
    void on(DispatchEvent event) {
        TenantContext.runAs(event.organizationId(), () -> {
            for (Notice notice : transactions.execute(status -> noticesFor(event))) {
                send(notice.driverId(), notice.message());
            }
        });
    }

    private record Notice(UUID driverId, PushMessage message) {
    }

    @Async
    @TransactionalEventListener
    void on(DriverMessagePosted posted) {
        if (!posted.fromOffice()) {
            return;
        }
        TenantContext.runAs(posted.organizationId(), () -> send(posted.driverId(),
                new PushMessage("Mensaje de la oficina", shortened(posted.body()), "chat")));
    }

    // Only what the office does: the driver knows what they did themselves
    private List<Notice> noticesFor(DispatchEvent event) {
        List<Notice> notices = new ArrayList<>();
        switch (event) {
            case StopReassigned e -> active(e.routeId()).ifPresent(target -> {
                String customer = stop(target, e.stopId()).map(TrackedStop::customerName).orElse("una parada");
                notices.add(new Notice(target.driverId(), new PushMessage("Nueva parada: " + customer,
                        "La oficina la agregó a tu ruta. Revisa el orden de tus paradas.", "route")));
                active(e.fromRouteId()).filter(source -> !source.driverId().equals(target.driverId()))
                        .ifPresent(source -> notices.add(new Notice(source.driverId(), new PushMessage(
                                "Ya no vas a " + customer, "La oficina pasó esa parada a otro camión.", "route"))));
            });
            case StopAdded e -> active(e.routeId()).ifPresent(route -> notices.add(new Notice(route.driverId(),
                    new PushMessage("Nueva parada: " + e.customerName(),
                            "La oficina agregó un pedido a tu ruta. Revisa el orden de tus paradas.", "route"))));
            case StopsResequenced e -> active(e.routeId()).ifPresent(route -> notices.add(new Notice(route.driverId(),
                    new PushMessage("Nuevo orden de paradas",
                            "La oficina reacomodó las paradas que te faltan. Revisa cuál sigue.", "route"))));
            case StopCancelled e -> active(e.routeId()).ifPresent(route -> notices.add(new Notice(route.driverId(),
                    new PushMessage("Parada cancelada: " + e.customerName(),
                            "Ya no tienes que ir. Sigue con la siguiente.", "route"))));
            case StopNoteAdded e -> active(e.routeId()).ifPresent(route -> {
                String customer = stop(route, e.stopId()).map(TrackedStop::customerName).orElse("Un cliente");
                notices.add(new Notice(route.driverId(), new PushMessage("Aviso de " + customer,
                        shortened(e.note()), "stop-" + e.stopId())));
            });
            case IncidentMessagePosted e when e.fromOffice() -> dispatch.route(e.routeId()).ifPresent(route ->
                    notices.add(new Notice(route.driverId(), new PushMessage("La oficina te respondió",
                            shortened(e.body()), "incident-" + e.incidentId()))));
            case RoutesCreated e -> active(e.routeId()).ifPresent(route -> notices.add(new Notice(route.driverId(),
                    new PushMessage(newRouteTitle(route.serviceDate()), "%s · %d paradas".formatted(
                            route.vehicleName(), route.stops().size()), "route"))));
            default -> {
            }
        }
        return notices;
    }

    private Optional<TrackedRoute> active(UUID routeId) {
        return dispatch.route(routeId).filter(route -> !"COMPLETED".equals(route.status()));
    }

    private static Optional<TrackedStop> stop(TrackedRoute route, UUID stopId) {
        return route.stops().stream().filter(stop -> stop.id().equals(stopId)).findFirst();
    }

    private String newRouteTitle(LocalDate day) {
        LocalDate today = LocalDate.now(clock.withZone(
                organizations.operatingSettings(TenantContext.requireOrganizationId()).timeZone()));
        if (day.equals(today)) {
            return "Tu ruta de hoy está lista";
        }
        if (day.equals(today.plusDays(1))) {
            return "Tu ruta de mañana está lista";
        }
        return "Tu ruta del " + day.format(DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", SPANISH)) + " está lista";
    }

    private static String shortened(String text) {
        return text.length() <= MAX_NOTE ? text : text.substring(0, MAX_NOTE - 1) + "…";
    }

    private void send(UUID driverId, PushMessage message) {
        List<PushSubscription> phones = transactions.execute(status -> subscriptions.ofDriver(driverId));
        for (PushSubscription phone : phones) {
            if (sender.send(phone, message) == PushResult.GONE) {
                transactions.executeWithoutResult(status -> subscriptions.delete(phone.deviceId()));
            }
        }
    }
}
