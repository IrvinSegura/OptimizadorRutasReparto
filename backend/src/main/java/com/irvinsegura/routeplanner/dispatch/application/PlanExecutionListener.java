package com.irvinsegura.routeplanner.dispatch.application;

import com.irvinsegura.routeplanner.dispatch.DispatchEvent.RoutesCreated;
import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteStatus;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopOrder;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopSnapshot;
import com.irvinsegura.routeplanner.dispatch.domain.model.StopStatus;
import com.irvinsegura.routeplanner.dispatch.domain.port.DispatchRepository;
import com.irvinsegura.routeplanner.organizations.OperatingSettings;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.planning.PlanPublished;
import com.irvinsegura.routeplanner.planning.PlanWithdrawn;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PublishedDepot;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PublishedPlan;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PublishedRoute;
import com.irvinsegura.routeplanner.planning.PublishedPlans.PublishedStop;
import com.irvinsegura.routeplanner.planning.PublishedPlans;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Turns a published plan into routes for the drivers, and takes them back when the plan is withdrawn before anyone
 * started. Both run after the planning transaction commits and are recorded in the event publication registry, so a
 * crash in between replays them on the next start; creating twice adds nothing.
 */
@Component
class PlanExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(PlanExecutionListener.class);

    private final PublishedPlans plans;
    private final DispatchRepository dispatch;
    private final Organizations organizations;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;

    PlanExecutionListener(PublishedPlans plans, DispatchRepository dispatch, Organizations organizations,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager) {
        this.plans = plans;
        this.dispatch = dispatch;
        this.organizations = organizations;
        this.events = events;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Async
    @TransactionalEventListener
    void on(PlanPublished event) {
        TenantContext.runAs(event.organizationId(), () -> transactions.executeWithoutResult(status ->
                // Withdrawn meanwhile: nothing to create
                plans.published(event.scenarioId()).ifPresent(plan -> create(event.organizationId(), plan))));
    }

    @Async
    @TransactionalEventListener
    void on(PlanWithdrawn event) {
        TenantContext.runAs(event.organizationId(), () -> transactions.executeWithoutResult(status -> {
            // Published again meanwhile: its routes belong to the new publication, which already cleared the old ones
            if (plans.published(event.scenarioId()).isPresent()) {
                return;
            }
            int deleted = dispatch.deleteUnstartedRoutesOf(event.scenarioId());
            log.info("Withdrew {} routes of scenario {}", deleted, event.scenarioId());
        }));
    }

    private void create(UUID organizationId, PublishedPlan plan) {
        OperatingSettings settings = organizations.operatingSettings(organizationId);
        // A withdrawal processed after this publication would find it published and leave its routes alone
        if (plan.publishedAt() != null) {
            dispatch.deleteUnstartedRoutesCreatedBefore(plan.scenarioId(), plan.publishedAt());
        }
        int created = 0;
        for (PublishedRoute published : plan.routes()) {
            PublishedDepot end = published.returnDepot();
            Route route = new Route(Ids.newId(), plan.scenarioId(), plan.serviceDate(), published.vehicleId(),
                    published.vehicleName(), published.plate(), published.driverId(), published.driverName(),
                    published.depotId(), published.depotName(),
                    new GeoPoint(published.depotLatitude(), published.depotLongitude()),
                    end == null ? null : end.id(), end == null ? null : end.name(),
                    end == null ? null : new GeoPoint(end.latitude(), end.longitude()), RouteStatus.ASSIGNED,
                    at(plan, settings, published.leavesAt()), at(plan, settings, published.returnsAt()),
                    published.distanceMeters(), null, null, null, null, null, null, null, settings.currency(), 0);
            List<Stop> stops = new ArrayList<>();
            for (PublishedStop stop : published.stops()) {
                List<StopOrder> orders = new ArrayList<>();
                for (int i = 0; i < stop.orderIds().size(); i++) {
                    String ref = i < stop.orderRefs().size() ? stop.orderRefs().get(i) : null;
                    orders.add(new StopOrder(stop.orderIds().get(i), ref, null, null));
                }
                StopSnapshot snapshot = new StopSnapshot(stop.customerCode(), stop.address(), stop.phone(),
                        stop.accessNotes(), stop.windows(), stop.delivery(), stop.pickup(), stop.notes());
                stops.add(new Stop(Ids.newId(), route.id(), stop.sequence(), stop.locationId(), stop.customerName(),
                        new GeoPoint(stop.latitude(), stop.longitude()), snapshot, stop.serviceSeconds(),
                        stop.amountDueCents(), at(plan, settings, stop.arrivesAt()),
                        at(plan, settings, stop.departsAt()), StopStatus.PENDING, null, null, null, null, null, 0,
                        orders));
            }
            if (dispatch.insertRoute(route, stops)) {
                created++;
                events.publishEvent(new RoutesCreated(organizationId, route.id(), plan.serviceDate(),
                        plan.scenarioId()));
            }
        }
        log.info("Created {} routes for scenario {}", created, plan.scenarioId());
    }

    // Plan times are wall-clock seconds since local midnight (a late route may pass 24 h and lands on the next day).
    // Adding them to the local date-time, not to the instant, keeps 09:00 at 09:00 on a daylight saving day
    private static Instant at(PublishedPlan plan, OperatingSettings settings, long secondsOfDay) {
        return plan.serviceDate().atStartOfDay().plusSeconds(secondsOfDay).atZone(settings.timeZone()).toInstant();
    }
}
