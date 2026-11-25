package com.irvinsegura.routeplanner.sales.application;

import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.fleet.FleetQueries;
import com.irvinsegura.routeplanner.fleet.FleetQueries.SalesRep;
import com.irvinsegura.routeplanner.sales.domain.model.SalesProblems.SalesNotFoundException;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan;
import com.irvinsegura.routeplanner.sales.domain.port.VisitPlanRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * How often each store is visited. Changing a store's frequency or days keeps its rep and days only while they
 * still fit; otherwise it waits for the next territory plan.
 */
@Service
public class VisitPlanService {

    private final VisitPlanRepository plans;
    private final CustomerQueries customers;
    private final FleetQueries fleet;
    private final Clock clock;

    VisitPlanService(VisitPlanRepository plans, CustomerQueries customers, FleetQueries fleet, Clock clock) {
        this.plans = plans;
        this.customers = customers;
        this.fleet = fleet;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<VisitPlanView> list() {
        List<VisitPlan> all = plans.all();
        Map<UUID, LocationDetails> locations = customers.locations(all.stream().map(VisitPlan::locationId).toList());
        Map<UUID, String> reps = fleet.salesReps().stream()
                .collect(Collectors.toMap(SalesRep::id, SalesRep::fullName));
        List<VisitPlanView> views = new ArrayList<>();
        for (VisitPlan plan : all) {
            views.add(view(plan, locations.get(plan.locationId()), reps));
        }
        views.sort(Comparator.comparing(VisitPlanView::customerName, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(VisitPlanView::label, Comparator.nullsLast(Comparator.naturalOrder())));
        return views;
    }

    @Transactional
    public VisitPlanView save(UUID locationId, VisitPlanCommand command) {
        LocationDetails location = customers.activeLocations(List.of(locationId)).get(locationId);
        if (location == null) {
            throw notFound();
        }
        VisitPlan changed = new VisitPlan(locationId, location.customerId(), command.frequency(),
                command.visitsPerWeek(), command.allowedDays(), command.visitMinutes(), null, List.of());
        VisitPlan saved = plans.find(locationId)
                .filter(current -> current.repId() != null && changed.fits(current.slots()))
                .map(current -> changed.placed(current.repId(), current.slots()))
                .orElse(changed);
        plans.save(saved, clock.instant());
        return view(saved, location, fleet.salesReps().stream()
                .collect(Collectors.toMap(SalesRep::id, SalesRep::fullName)));
    }

    @Transactional
    public void delete(UUID locationId) {
        if (!plans.delete(locationId)) {
            throw notFound();
        }
    }

    /**
     * Adds every active store's location that has no visit plan yet, on the days it receives if it has windows on
     * some of them, else Monday to Saturday.
     *
     * @return how many were added
     */
    @Transactional
    public int addAll(VisitFrequency frequency, int visitsPerWeek, int visitMinutes) {
        List<VisitPlan> missing = new ArrayList<>();
        for (LocationDetails location : customers.activeLocations(null).values()) {
            Set<DayOfWeek> days = location.windows().keySet().stream()
                    .filter(day -> day != DayOfWeek.SUNDAY && !location.windowsOn(day).isEmpty())
                    .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
            if (days.size() < visitsPerWeek) {
                days = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY);
            }
            missing.add(new VisitPlan(location.locationId(), location.customerId(), frequency, visitsPerWeek, days,
                    visitMinutes, null, List.of()));
        }
        return plans.addMissing(missing, clock.instant());
    }

    private static VisitPlanView view(VisitPlan plan, LocationDetails location, Map<UUID, String> reps) {
        return new VisitPlanView(plan.locationId(), plan.customerId(),
                location == null ? null : location.customerCode(), location == null ? null : location.customerName(),
                location == null ? null : location.label(), location == null ? null : location.address(),
                location != null && location.point() != null, plan.frequency(), plan.visitsPerWeek(),
                plan.allowedDays().stream().sorted().toList(), plan.visitMinutes(), plan.repId(),
                plan.repId() == null ? null : reps.get(plan.repId()),
                plan.slots().stream().map(VisitFrequency.Slot::index).sorted().toList());
    }

    private static SalesNotFoundException notFound() {
        return new SalesNotFoundException("VISIT_PLAN_NOT_FOUND", "Store location not found");
    }

    public record VisitPlanCommand(VisitFrequency frequency, int visitsPerWeek, Set<DayOfWeek> allowedDays,
            int visitMinutes) {
    }

    /**
     * @param mapped whether the location is on the map; one that is not is left out of the territory
     * @param slots the days of the cycle it is visited on, 0 to 27: week × 7 + weekday, Monday 0
     */
    public record VisitPlanView(UUID locationId, UUID customerId, String customerCode, String customerName,
            String label, String address, boolean mapped, VisitFrequency frequency, int visitsPerWeek,
            List<DayOfWeek> allowedDays, int visitMinutes, UUID repId, String repName, List<Integer> slots) {
    }
}
