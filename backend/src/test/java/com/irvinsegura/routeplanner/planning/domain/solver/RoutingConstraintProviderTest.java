package com.irvinsegura.routeplanner.planning.domain.solver;

import ai.timefold.solver.core.api.domain.solution.ConstraintWeightOverrides;
import ai.timefold.solver.core.api.score.HardMediumSoftScore;
import ai.timefold.solver.core.api.score.stream.test.ConstraintVerifier;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.planning.domain.solver.Visit.Priority;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Each rule on its own, on a tiny map: a depot (0) and two stores (1, 2), ten minutes and 5 km apart from each other.
 */
class RoutingConstraintProviderTest {

    private static final long EIGHT = 8 * 3600;
    private static final TravelTimes TRAVEL = new TravelTimes(
            new long[][] {{0, 600, 600}, {600, 0, 600}, {600, 600, 0}},
            new long[][] {{0, 5000, 5000}, {5000, 0, 5000}, {5000, 5000, 0}});

    private final ConstraintVerifier<RoutingConstraintProvider, RoutePlan> verifier = ConstraintVerifier.build(
            new RoutingConstraintProvider(), RoutePlan.class, VehicleShift.class, Visit.class);

    @Test
    void capacityIsCheckedAtTheFullestPointOfTheRoute() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 6}, Set.of());
        // Leaves with 5 boxes, drops them at the first store and picks up 8 empty crates: 8 on board, 2 over 6
        Visit first = visit("a", 1, new long[] {100, 5}, new long[] {0, 8});
        Visit second = visit("b", 2, new long[] {0, 0}, new long[] {0, 0});

        verifier.verifyThat(RoutingConstraintProvider::vehicleCapacity)
                .givenSolution(plan(List.of(shift), first, second).routing(shift, first, second))
                .settingAllShadowVariables()
                .penalizesBy(334);
    }

    @Test
    void aFullVehicleWithinCapacityIsFine() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        Visit first = visit("a", 1, new long[] {600, 5}, new long[] {0, 0});
        Visit second = visit("b", 2, new long[] {400, 5}, new long[] {0, 0});

        verifier.verifyThat(RoutingConstraintProvider::vehicleCapacity)
                .givenSolution(plan(List.of(shift), first, second).routing(shift, first, second))
                .settingAllShadowVariables()
                .hasNoImpact();
    }

    @Test
    void arrivingAfterTheWindowClosesCountsTheMinutesLateBeyondTheTolerance() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        // Arrives 08:10; the store receives until 08:05 and the organization tolerates 2 minutes
        Visit late = windowed("a", 1, EIGHT, EIGHT + 300, 120);

        verifier.verifyThat(RoutingConstraintProvider::timeWindow)
                .givenSolution(plan(List.of(shift), late).routing(shift, late))
                .settingAllShadowVariables()
                .penalizesBy(3);
    }

    @Test
    void arrivingWithinTheToleranceIsOnTime() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        Visit almost = windowed("a", 1, EIGHT, EIGHT + 300, 300);

        verifier.verifyThat(RoutingConstraintProvider::timeWindow)
                .givenSolution(plan(List.of(shift), almost).routing(shift, almost))
                .settingAllShadowVariables()
                .hasNoImpact();
    }

    @Test
    void aSecondWindowLaterInTheDayIsUsedWhenTheFirstOneIsMissed() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        Visit twoWindows = new Visit("a", 1, new long[] {0, 0}, new long[] {0, 0},
                new long[][] {{EIGHT - 3600, EIGHT}, {EIGHT + 3600, EIGHT + 7200}}, 600, Priority.NORMAL, Set.of(), 0);

        verifier.verifyThat(RoutingConstraintProvider::timeWindow)
                .givenSolution(plan(List.of(shift), twoWindows).routing(shift, twoWindows))
                .settingAllShadowVariables()
                .hasNoImpact();
    }

    @Test
    void returningAfterTheShiftEndsCountsTheMinutesOver() {
        // Leaves 08:00, arrives 08:10, serves 10 minutes, back 08:30; the shift ends 08:20
        VehicleShift shift = shift(EIGHT, EIGHT + 1200, 9 * 3600, new long[] {1000, 10}, Set.of());
        Visit visit = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});

        verifier.verifyThat(RoutingConstraintProvider::shiftEnd)
                .givenSolution(plan(List.of(shift), visit).routing(shift, visit))
                .settingAllShadowVariables()
                .penalizesBy(10);
    }

    @Test
    void aWorkdayLongerThanTheDriversMaximumCountsTheMinutesOver() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 900, new long[] {1000, 10}, Set.of());
        Visit visit = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});

        verifier.verifyThat(RoutingConstraintProvider::maxWorkday)
                .givenSolution(plan(List.of(shift), visit).routing(shift, visit))
                .settingAllShadowVariables()
                .penalizesBy(15);
    }

    @Test
    void theWorkdayStartsWhenTheTruckMustLeaveNotWhenTheShiftOpens() {
        // The store opens at 10:00: leaving at 09:50 makes a 30-minute day, within the 45-minute maximum
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 45 * 60, new long[] {1000, 10}, Set.of());
        Visit visit = windowed("a", 1, EIGHT + 7200, EIGHT + 10800, 0);

        verifier.verifyThat(RoutingConstraintProvider::maxWorkday)
                .givenSolution(plan(List.of(shift), visit).routing(shift, visit))
                .settingAllShadowVariables()
                .hasNoImpact();
    }

    @Test
    void aStopNeedingSomethingTheVehicleLacksIsPenalized() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10},
                Set.of(VehicleSkill.LIFTGATE));
        Visit cold = new Visit("a", 1, new long[] {0, 0}, new long[] {0, 0}, new long[0][], 600, Priority.NORMAL,
                Set.of(VehicleSkill.REFRIGERATED), 0);
        Visit heavy = new Visit("b", 2, new long[] {0, 0}, new long[] {0, 0}, new long[0][], 600, Priority.NORMAL,
                Set.of(VehicleSkill.LIFTGATE), 0);

        verifier.verifyThat(RoutingConstraintProvider::requiredSkills)
                .givenSolution(plan(List.of(shift), cold, heavy).routing(shift, cold, heavy))
                .settingAllShadowVariables()
                .penalizesBy(1);
    }

    @Test
    void ordersLeftOutWeighByPriority() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        Visit normal = prioritized("a", 1, Priority.NORMAL);
        Visit high = prioritized("b", 2, Priority.HIGH);

        verifier.verifyThat(RoutingConstraintProvider::unassigned)
                .givenSolution(plan(List.of(shift), normal, high).plan())
                .settingAllShadowVariables()
                .penalizesBy(11);
    }

    @Test
    void aMustDeliverOrderLeftOutBreaksAHardRuleInstead() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        Visit must = prioritized("a", 1, Priority.MUST_DELIVER);
        Visit normal = prioritized("b", 2, Priority.NORMAL);

        verifier.verifyThat(RoutingConstraintProvider::mustDeliverUnassigned)
                .givenSolution(plan(List.of(shift), must, normal).plan())
                .settingAllShadowVariables()
                .penalizesBy(1);
        verifier.verifyThat(RoutingConstraintProvider::unassigned)
                .givenSolution(plan(List.of(shift), must, normal).plan())
                .settingAllShadowVariables()
                .penalizesBy(1);
    }

    @Test
    void costsCountKilometersHoursAndTheVehiclesTakenOut() {
        // Depot, store, depot: 10 km and 30 minutes of work; the unused vehicle costs nothing
        verifier.verifyThat(RoutingConstraintProvider::distanceCost)
                .givenSolution(oneStoreWithAnIdleVehicle())
                .settingAllShadowVariables()
                .penalizesBy(9_000);
        verifier.verifyThat(RoutingConstraintProvider::timeCost)
                .givenSolution(oneStoreWithAnIdleVehicle())
                .settingAllShadowVariables()
                .penalizesBy(7_500);
        verifier.verifyThat(RoutingConstraintProvider::vehicleFixedCost)
                .givenSolution(oneStoreWithAnIdleVehicle())
                .settingAllShadowVariables()
                .penalizesBy(40_000);
    }

    @Test
    void spreadingTheVisitsCostsLessTheFewerRoutesTheyShare() {
        // Under the fewer-vehicles profile: a tenth of the 400.00 fixed cost, times each vehicle's share of the 4 visits
        // and the share left. 3 and 1 cost 7.50 each; 2 and 2, 10.00 each; all 4 on one vehicle, nothing
        assertSpread(WeightProfile.FEWER_VEHICLES, 3, 1, 1_500);
        assertSpread(WeightProfile.FEWER_VEHICLES, 2, 2, 2_000);
        assertSpread(WeightProfile.FEWER_VEHICLES, 4, 0, 0);
    }

    @Test
    void spreadingTheVisitsIsFreeUnlessTheProfileAsksForFewerVehicles() {
        // It takes trucks out by adding kilometers, so the other profiles leave it off
        assertSpread(WeightProfile.BALANCED, 2, 2, 0);
        assertSpread(WeightProfile.FEWER_KILOMETERS, 2, 2, 0);
    }

    private void assertSpread(WeightProfile profile, int onFirst, int onSecond, long penalty) {
        VehicleShift first = new VehicleShift("first", 0, 0, EIGHT, EIGHT + 8 * 3600, 9 * 3600,
                new long[] {1000, 10}, Set.of(), 40_000, 900, 15_000, TRAVEL);
        VehicleShift second = new VehicleShift("second", 0, 0, EIGHT, EIGHT + 8 * 3600, 9 * 3600,
                new long[] {1000, 10}, Set.of(), 40_000, 900, 15_000, TRAVEL);
        List<Visit> visits = List.of(visit("a", 1, new long[] {0, 0}, new long[] {0, 0}),
                visit("b", 2, new long[] {0, 0}, new long[] {0, 0}), visit("c", 1, new long[] {0, 0}, new long[] {0, 0}),
                visit("d", 2, new long[] {0, 0}, new long[] {0, 0}));
        RoutePlan plan = plan(List.of(first, second), visits.toArray(Visit[]::new)).plan();
        // A verifier for one constraint takes only that constraint's weight
        HardMediumSoftScore weight = profile.weights().getConstraintWeight(RoutingConstraintProvider.ROUTE_SPREAD);
        plan.setWeights(weight == null ? ConstraintWeightOverrides.none()
                : ConstraintWeightOverrides.of(Map.of(RoutingConstraintProvider.ROUTE_SPREAD, weight)));
        first.getVisits().addAll(visits.subList(0, onFirst));
        second.getVisits().addAll(visits.subList(onFirst, onFirst + onSecond));
        verifier.verifyThat(RoutingConstraintProvider::routeSpread)
                .givenSolution(plan)
                .settingAllShadowVariables()
                .penalizesBy(penalty);
    }

    @Test
    void emissionsOnlyWeighUnderTheLowerEmissionsProfile() {
        // depot → a → b → depot is 15 km; at 429 g per km, 6,435 g of CO2
        assertEmissions(WeightProfile.LOWER_EMISSIONS, 429, 6_435);
        assertEmissions(WeightProfile.BALANCED, 429, 0);
        assertEmissions(WeightProfile.FEWER_KILOMETERS, 429, 0);
        // A vehicle whose emissions are unknown (a plan made before they were kept) adds nothing
        assertEmissions(WeightProfile.LOWER_EMISSIONS, 0, 0);
    }

    private void assertEmissions(WeightProfile profile, long gramsPerKm, long penalty) {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        shift.setCo2GramsPerKm(gramsPerKm);
        Visit first = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        Visit second = visit("b", 2, new long[] {0, 0}, new long[] {0, 0});
        RoutePlan plan = plan(List.of(shift), first, second).routing(shift, first, second);
        HardMediumSoftScore weight = profile.weights().getConstraintWeight(RoutingConstraintProvider.EMISSIONS);
        plan.setWeights(weight == null ? ConstraintWeightOverrides.none()
                : ConstraintWeightOverrides.of(Map.of(RoutingConstraintProvider.EMISSIONS, weight)));
        verifier.verifyThat(RoutingConstraintProvider::emissions)
                .givenSolution(plan)
                .settingAllShadowVariables()
                .penalizesBy(penalty);
    }

    @Test
    void waitingForAStoreToOpenCountsExceptAtTheFirstStop() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        // The first stop opens at 08:30, but the truck can just leave later. It reaches the second at 08:50, which
        // opens at 09:20: 30 minutes waiting
        Visit first = windowed("a", 1, EIGHT + 1800, EIGHT + 7200, 0);
        Visit second = windowed("b", 2, EIGHT + 4800, EIGHT + 7200, 0);

        verifier.verifyThat(RoutingConstraintProvider::waitingTime)
                .givenSolution(plan(List.of(shift), first, second).routing(shift, first, second))
                .settingAllShadowVariables()
                .penalizesBy(30);
    }

    @Test
    void aTruckArrivingWhileItsTypeIsKeptOutOfTheZoneBreaksTheRule() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        shift.setVehicleType("TRUCK_10T");
        // Arrives 08:10; downtown is closed to large trucks from 07:00 to 10:00
        Visit downtown = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        downtown.setZoneRules(List.of(new ZoneRule("centro", Set.of("TRUCK_10T"), 7 * 3600, 10 * 3600)));

        verifier.verifyThat(RoutingConstraintProvider::restrictedZone)
                .givenSolution(plan(List.of(shift), downtown).routing(shift, downtown))
                .settingAllShadowVariables()
                .penalizesBy(1);
    }

    @Test
    void aZoneLetsInOtherTypesAndAnyTypeOutsideItsHours() {
        VehicleShift van = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        van.setVehicleType("VAN");
        Visit closedToTrucks = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        closedToTrucks.setZoneRules(List.of(new ZoneRule("centro", Set.of("TRUCK_10T"), 0, 0)));
        // Closed to vans only at night, from 22:00 to 06:00
        Visit closedAtNight = visit("b", 2, new long[] {0, 0}, new long[] {0, 0});
        closedAtNight.setZoneRules(List.of(new ZoneRule("barrio", Set.of("VAN"), 22 * 3600, 6 * 3600)));

        verifier.verifyThat(RoutingConstraintProvider::restrictedZone)
                .givenSolution(plan(List.of(van), closedToTrucks, closedAtNight).routing(van, closedToTrucks,
                        closedAtNight))
                .settingAllShadowVariables()
                .hasNoImpact();
    }

    @Test
    void aStopServedByAnotherDriverThanTheOneItPrefersCostsOnce() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        shift.setDriverId("juan");
        Visit wantsPedro = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        wantsPedro.setPreferredDriverId("pedro");
        Visit wantsJuan = visit("b", 2, new long[] {0, 0}, new long[] {0, 0});
        wantsJuan.setPreferredDriverId("juan");

        verifier.verifyThat(RoutingConstraintProvider::preferredDriver)
                .givenSolution(plan(List.of(shift), wantsPedro, wantsJuan).routing(shift, wantsPedro, wantsJuan))
                .settingAllShadowVariables()
                .penalizesBy(1);
    }

    @Test
    void servingOutsideThePreferredHoursCountsTheMinutesAway() {
        VehicleShift shift = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        // Served at 08:10; the store would rather receive from 09:00: 50 minutes early
        Visit early = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        early.setPreferredWindow(new long[] {9 * 3600, 10 * 3600});

        verifier.verifyThat(RoutingConstraintProvider::preferredWindow)
                .givenSolution(plan(List.of(shift), early).routing(shift, early))
                .settingAllShadowVariables()
                .penalizesBy(50);
    }

    @Test
    void unevenWorkdaysCostAndASingleRouteDoesNot() {
        VehicleShift busy = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        VehicleShift light = new VehicleShift("light", 0, 0, EIGHT, EIGHT + 8 * 3600, 9 * 3600,
                new long[] {1000, 10}, Set.of(), 40_000, 900, 15_000, TRAVEL);
        Visit first = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        Visit second = visit("b", 2, new long[] {0, 0}, new long[] {0, 0});

        RoutePlan uneven = plan(List.of(busy, light), first, second).routing(busy, first, second);
        verifier.verifyThat(RoutingConstraintProvider::workloadBalance)
                .givenSolution(uneven)
                .settingAllShadowVariables()
                .hasNoImpact();

        VehicleShift busy2 = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        VehicleShift light2 = new VehicleShift("light", 0, 0, EIGHT, EIGHT + 8 * 3600, 9 * 3600,
                new long[] {1000, 10}, Set.of(), 40_000, 900, 15_000, TRAVEL);
        Visit a = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        Visit b = visit("b", 2, new long[] {0, 0}, new long[] {0, 0});
        Visit c = visit("c", 1, new long[] {0, 0}, new long[] {0, 0});
        busy2.getVisits().addAll(List.of(a, b));
        light2.getVisits().add(c);
        // 50 minutes against 30: one route is longer than the other
        verifier.verifyThat(RoutingConstraintProvider::workloadBalance)
                .givenSolution(new RoutePlan(TRAVEL, new ArrayList<>(List.of(busy2, light2)), List.of(a, b, c),
                        ConstraintWeightOverrides.none()))
                .settingAllShadowVariables()
                .penalizes();
    }

    private static RoutePlan oneStoreWithAnIdleVehicle() {
        VehicleShift used = shift(EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10}, Set.of());
        VehicleShift idle = new VehicleShift("idle", 0, 0, EIGHT, EIGHT + 8 * 3600, 9 * 3600, new long[] {1000, 10},
                Set.of(), 40_000, 900, 15_000, TRAVEL);
        Visit visit = visit("a", 1, new long[] {0, 0}, new long[] {0, 0});
        return plan(List.of(used, idle), visit).routing(used, visit);
    }

    private static VehicleShift shift(long start, long end, long maxWork, long[] capacity, Set<VehicleSkill> skills) {
        return new VehicleShift("truck", 0, 0, start, end, maxWork, capacity, skills, 40_000, 900, 15_000, TRAVEL);
    }

    private static Visit visit(String id, int location, long[] delivery, long[] pickup) {
        return new Visit(id, location, delivery, pickup, new long[0][], 600, Priority.NORMAL, Set.of(), 0);
    }

    private static Visit windowed(String id, int location, long opens, long closes, long tolerance) {
        return new Visit(id, location, new long[] {0, 0}, new long[] {0, 0}, new long[][] {{opens, closes}}, 600,
                Priority.NORMAL, Set.of(), tolerance);
    }

    private static Visit prioritized(String id, int location, Priority priority) {
        return new Visit(id, location, new long[] {0, 0}, new long[] {0, 0}, new long[0][], 600, priority, Set.of(),
                0);
    }

    private static PlanBuilder plan(List<VehicleShift> shifts, Visit... visits) {
        return new PlanBuilder(new RoutePlan(TRAVEL, new ArrayList<>(shifts), List.of(visits),
                ConstraintWeightOverrides.none()));
    }

    private record PlanBuilder(RoutePlan plan) {

        RoutePlan routing(VehicleShift shift, Visit... visits) {
            shift.getVisits().addAll(List.of(visits));
            return plan;
        }
    }
}
