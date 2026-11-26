package com.irvinsegura.routeplanner.planning.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RouteNotFoundException;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.RouteSheet;
import com.irvinsegura.routeplanner.planning.domain.model.RouteDocuments.SheetStop;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RouteDocumentsTest {

    private static final UUID DEPOT = UUID.randomUUID();
    private static final UUID TRUCK = UUID.randomUUID();
    private static final UUID VAN = UUID.randomUUID();

    @Test
    void theSheetFollowsTheDeliveryOrderAndTheManifestTheReverse() {
        PlanningScenario scenario = scenario(solution(List.of(
                new PlannedRoute(TRUCK, 25_200, 43_200, 54_000, 7_200, 18_000, 90_000, List.of(60_000L, 30L),
                        List.of(stop("c"), stop("a"), stop("b")), false),
                new PlannedRoute(VAN, 0, 0, 0, 0, 0, 0, List.of(0L, 0L), List.of(), false))));

        RouteSheet sheet = RouteDocuments.sheetOf(scenario, TRUCK);

        assertThat(sheet.vehicleName()).isEqualTo("Camión 1");
        assertThat(sheet.depotName()).isEqualTo("CEDIS Apodaca");
        assertThat(sheet.stops()).extracting(SheetStop::customerName).containsExactly("Tienda C", "Tienda A",
                "Tienda B");
        assertThat(sheet.stops()).extracting(SheetStop::sequence).containsExactly(1, 2, 3);
        // b only collects empties: nothing of it goes on the truck
        assertThat(sheet.loadingOrder()).extracting(SheetStop::customerName).containsExactly("Tienda A", "Tienda C");
        assertThat(sheet.totalDelivery()).containsExactly(45_000L, 18L);
        assertThat(sheet.totalPickup()).containsExactly(5_000L, 0L);
        assertThat(sheet.collects()).isTrue();
        assertThat(sheet.amountDueCents()).isEqualTo(150_000);
        assertThat(sheet.orderCount()).isEqualTo(4);
    }

    @Test
    void onlyVehiclesWithStopsHaveARoute() {
        PlanningScenario scenario = scenario(solution(List.of(
                new PlannedRoute(TRUCK, 25_200, 43_200, 54_000, 7_200, 18_000, 90_000, List.of(60_000L, 30L),
                        List.of(stop("a")), false),
                new PlannedRoute(VAN, 0, 0, 0, 0, 0, 0, List.of(0L, 0L), List.of(), false))));

        assertThat(RouteDocuments.sheetsOf(scenario)).hasSize(1);
        assertThatThrownBy(() -> RouteDocuments.sheetOf(scenario, VAN)).isInstanceOf(RouteNotFoundException.class);
        assertThatThrownBy(() -> RouteDocuments.sheetOf(scenario, UUID.randomUUID()))
                .isInstanceOf(RouteNotFoundException.class);
    }

    @Test
    void anUnsolvedScenarioHasNothingToPrint() {
        assertThatThrownBy(() -> RouteDocuments.sheetsOf(scenario(null))).isInstanceOf(PlanStateException.class);
    }

    private static PlannedStop stop(String visitId) {
        return new PlannedStop(visitId, 30_000, 30_000, 30_600, 0, 0, false);
    }

    private static ScenarioSolution solution(List<PlannedRoute> routes) {
        return new ScenarioSolution(0, 0, -1_000, true, routes, List.of(),
                new Kpis(1, 2, 4, 0, 54_000, 7_200, 18_000, 0, 0, 90_000));
    }

    private static PlanningScenario scenario(ScenarioSolution solution) {
        ScenarioProblem problem = new ScenarioProblem(List.of("WEIGHT", "BOXES"), 10, 12_000,
                List.of(new ProblemDepot(DEPOT, "CEDIS Apodaca", 25.7781, -100.1880)),
                List.of(shift(TRUCK, "Camión 1"), shift(VAN, "Camioneta 2")),
                List.of(visit("a", List.of("P-1", "P-2"), List.of(25_000L, 12L), List.of(0L, 0L), 150_000L),
                        visit("b", List.of("P-3"), List.of(0L, 0L), List.of(5_000L, 0L), null),
                        visit("c", List.of("P-4"), List.of(20_000L, 6L), List.of(0L, 0L), 0L)),
                List.of());
        return new PlanningScenario(UUID.randomUUID(), LocalDate.of(2026, 11, 12), null, "Jueves",
                ScenarioStatus.DRAFT, WeightProfile.BALANCED, 30, problem, solution, null, null, 0, Instant.now());
    }

    private static ProblemShift shift(UUID vehicleId, String name) {
        return new ProblemShift(vehicleId, name, "NL-" + name.length(), UUID.randomUUID(), "Juan Pérez", DEPOT,
                LocalTime.of(7, 0), LocalTime.of(17, 0), 540, List.of(3_500_000L, 300L), Set.of(), 50_000, 800);
    }

    private static ProblemVisit visit(String id, List<String> refs, List<Long> delivery, List<Long> pickup,
            Long amountDue) {
        return new ProblemVisit(id, refs.stream().map(ref -> UUID.randomUUID()).toList(), refs, UUID.randomUUID(),
                "T-" + id, "Tienda " + id.toUpperCase(), "Av. Juárez 100", 25.68, -100.31, List.of(), 600, delivery,
                pickup, "NORMAL", Set.of(), null, null, amountDue, null);
    }
}
