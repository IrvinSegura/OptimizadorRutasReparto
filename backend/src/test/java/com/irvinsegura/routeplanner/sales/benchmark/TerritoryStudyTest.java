package com.irvinsegura.routeplanner.sales.benchmark;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static org.assertj.core.api.Assertions.assertThat;

import ai.timefold.solver.core.api.solver.SolverFactory;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritoryPlace;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritoryRep;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySeed;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution.TerritoryLimits;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolverConfig;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritoryVisit;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The territory optimizer against what a planner does by hand: cut the map into slices around the depot, one per
 * rep, and each slice into days the same way (a sweep). Synthetic stores spread over a city of 16 × 12 km, clustered
 * in neighborhoods, with every frequency. Measures how spread each rep's day is, how uneven the days are, and, after
 * adding a tenth more stores, how many existing stores the second run moves. Writes
 * {@code benchmarks/results/territory.md}.
 */
@Tag("benchmark")
class TerritoryStudyTest {

    private static final Path ROOT = Path.of(System.getProperty("benchmark.root", "../benchmarks"));
    private static final Set<DayOfWeek> WEEK = EnumSet.range(MONDAY, SATURDAY);
    private static final double CENTER_LATITUDE = 19.42;
    private static final double CENTER_LONGITUDE = -99.15;
    private static final int SEEDS = 3;
    private static final Duration LIMIT = Duration.ofSeconds(Long.getLong("benchmark.seconds", 30));

    record Scenario(String name, int stores, int reps, int maxPerDay) {
    }

    record Measure(boolean feasible, double spreadKm, double unevenMinutes, double busiestMinutes) {
    }

    @Test
    void optimizedTerritoriesAreTighterAndEvenerThanASweep() throws IOException {
        List<Scenario> scenarios = List.of(new Scenario("Chica", 150, 3, 30), new Scenario("Mediana", 400, 6, 30),
                new Scenario("Grande", 800, 10, 30));
        StringBuilder table = new StringBuilder();
        List<Runnable> checks = new ArrayList<>();
        table.append("# Territorio de preventa (datos sintéticos)\n\n")
                .append(LocalDate.now()).append(" · ").append(SEEDS).append(" semillas por escenario · ")
                .append(LIMIT.toSeconds()).append(" s por corrida\n\n")
                .append("""
                        Tiendas en una ciudad de 16 × 12 km agrupadas en colonias: 60 % semanales (una de cada cinco
                        dos veces por semana), 25 % cada dos semanas y 15 % cada cuatro, 10 min por visita, vendedores
                        de lunes a sábado que salen del mismo almacén. El **barrido** es lo que se haría a mano: rebanar
                        el mapa alrededor de su centro, una rebanada por vendedor, y cada rebanada en días de la misma
                        forma; el primer territorio parte de ahí y el optimizador lo mejora. **Dispersión** es la distancia promedio de cada tienda al centro de las tiendas de su
                        día; **desbalance**, la diferencia de minutos de visita entre el día más cargado y el más
                        ligero de cada vendedor, en promedio. **Cambios** cuenta las tiendas que ya tenían vendedor y
                        días a las que la segunda corrida, con 10 % más tiendas, les cambia algo.

                        | Escenario | Tiendas | Vendedores | Factible | Dispersión barrido | Dispersión optimizada | Desbalance barrido | Desbalance optimizado | Día más largo (min) | Cambios al agregar 10 % |
                        |---|---:|---:|---|---:|---:|---:|---:|---:|---:|
                        """);
        for (Scenario scenario : scenarios) {
            double sweepSpread = 0;
            double sweepUneven = 0;
            double spread = 0;
            double uneven = 0;
            double busiest = 0;
            double moved = 0;
            boolean feasible = true;
            for (int seed = 1; seed <= SEEDS; seed++) {
                Random random = new Random(seed * 31L + scenario.stores());
                List<TerritoryRep> reps = reps(scenario.reps());
                List<Store> stores = stores(scenario.stores(), random);
                TerritorySolution sweep = sweep(stores, reps, scenario.maxPerDay());
                Measure before = measure(sweep);
                TerritorySolution solved = solve(problem(stores, reps, scenario.maxPerDay(), null));
                Measure after = measure(solved);
                sweepSpread += before.spreadKm();
                sweepUneven += before.unevenMinutes();
                spread += after.spreadKm();
                uneven += after.unevenMinutes();
                busiest = Math.max(busiest, after.busiestMinutes());
                feasible &= after.feasible();

                List<Store> grown = new ArrayList<>(stores);
                grown.addAll(stores(scenario.stores() / 10, random).stream()
                        .map(store -> store.renamed("n" + store.id()))
                        .toList());
                TerritorySolution again = solve(problem(grown, reps, scenario.maxPerDay(), solved));
                moved += moved(solved, again);
            }
            table.append(String.format(Locale.ROOT,
                    "| %s | %d | %d | %s | %.2f km | %.2f km | %.0f min | %.0f min | %.0f | %.1f %% |\n",
                    scenario.name(), scenario.stores(), scenario.reps(), feasible ? "Sí" : "No",
                    sweepSpread / SEEDS, spread / SEEDS, sweepUneven / SEEDS, uneven / SEEDS, busiest,
                    100 * moved / SEEDS / scenario.stores()));
            double tighter = spread;
            double tighterThan = sweepSpread;
            double evener = uneven;
            double evenerThan = sweepUneven;
            checks.add(() -> {
                assertThat(tighter).as(scenario.name() + " spread").isLessThan(tighterThan);
                assertThat(evener).as(scenario.name() + " uneven").isLessThanOrEqualTo(evenerThan);
            });
        }
        Path results = ROOT.resolve("results");
        Files.createDirectories(results);
        Files.writeString(results.resolve("territory.md"), table.toString().replace("\r\n", "\n"),
                StandardCharsets.UTF_8);
        // Checked after writing, so a miss still leaves the numbers to look at
        checks.forEach(Runnable::run);
    }

    record Store(String id, double latitude, double longitude, VisitFrequency frequency, int perWeek) {

        Store renamed(String newId) {
            return new Store(newId, latitude, longitude, frequency, perWeek);
        }
    }

    private static List<TerritoryRep> reps(int count) {
        List<TerritoryRep> reps = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            reps.add(new TerritoryRep("rep" + i, WEEK, CENTER_LATITUDE, CENTER_LONGITUDE));
        }
        return reps;
    }

    // Neighborhoods of about 1 km around random centers, like stores along a city's commercial streets
    private static List<Store> stores(int count, Random random) {
        int neighborhoods = Math.max(4, count / 25);
        double[][] centers = new double[neighborhoods][];
        for (int i = 0; i < neighborhoods; i++) {
            centers[i] = new double[] {CENTER_LATITUDE + (random.nextDouble() - 0.5) * 0.108,
                    CENTER_LONGITUDE + (random.nextDouble() - 0.5) * 0.152};
        }
        List<Store> stores = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double[] center = centers[random.nextInt(neighborhoods)];
            double roll = random.nextDouble();
            VisitFrequency frequency = roll < 0.6 ? VisitFrequency.WEEKLY
                    : roll < 0.85 ? VisitFrequency.FORTNIGHTLY : VisitFrequency.FOUR_WEEKLY;
            int perWeek = frequency == VisitFrequency.WEEKLY && random.nextDouble() < 0.2 ? 2 : 1;
            stores.add(new Store("s" + i, center[0] + random.nextGaussian() * 0.005,
                    center[1] + random.nextGaussian() * 0.005, frequency, perWeek));
        }
        return stores;
    }

    private static TerritorySolution problem(List<Store> stores, List<TerritoryRep> reps, int maxPerDay,
            TerritorySolution previous) {
        Map<String, TerritoryPlace> before = new HashMap<>();
        Map<String, List<Slot>> beforeSlots = new HashMap<>();
        if (previous != null) {
            previous.getPlaces().forEach(place -> before.put(place.getId(), place));
            previous.getVisits().forEach(visit -> beforeSlots
                    .computeIfAbsent(visit.getPlace().getId(), id -> new ArrayList<>()).add(visit.getSlot()));
        }
        List<TerritoryPlace> places = new ArrayList<>();
        List<TerritoryVisit> visits = new ArrayList<>();
        for (Store store : stores) {
            TerritoryPlace old = before.get(store.id());
            String currentRep = old == null ? null : old.getRep().id();
            TerritoryPlace place = new TerritoryPlace(store.id(), store.latitude(), store.longitude(), 10,
                    store.frequency(), store.perWeek(), currentRep, reps);
            if (old != null) {
                place.setRep(reps.stream().filter(rep -> rep.id().equals(currentRep)).findFirst().orElseThrow());
            }
            places.add(place);
            List<Slot> slots = beforeSlots.getOrDefault(store.id(), List.of());
            for (int i = 0; i < store.perWeek(); i++) {
                Slot current = i < slots.size() ? slots.get(i) : null;
                TerritoryVisit visit = new TerritoryVisit(store.id() + "#" + i, place,
                        store.frequency().slots(WEEK), current);
                visit.setSlot(current);
                visits.add(visit);
            }
        }
        return new TerritorySolution(reps, places, visits, new TerritoryLimits(maxPerDay));
    }

    private static TerritorySolution solve(TerritorySolution problem) {
        TerritorySeed.sweep(problem);
        return SolverFactory.<TerritorySolution>create(TerritorySolverConfig.create(LIMIT)).buildSolver()
                .solve(problem);
    }

    /** What a planner would draw by hand, and where the solver starts: the product's own sweep. */
    private static TerritorySolution sweep(List<Store> stores, List<TerritoryRep> reps, int maxPerDay) {
        TerritorySolution problem = problem(stores, reps, maxPerDay, null);
        TerritorySeed.sweep(problem);
        return problem;
    }

    private static Measure measure(TerritorySolution solution) {
        Map<String, List<TerritoryPlace>> days = new HashMap<>();
        Map<String, int[]> minutes = new HashMap<>();
        int limit = solution.getLimits().maxVisitsPerDay();
        for (TerritoryVisit visit : solution.getVisits()) {
            String rep = visit.getPlace().getRep().id();
            for (int day : visit.cycleDays()) {
                days.computeIfAbsent(rep + "/" + day, key -> new ArrayList<>()).add(visit.getPlace());
                minutes.computeIfAbsent(rep, key -> new int[28])[day] += visit.getPlace().getVisitMinutes();
            }
        }
        boolean feasible = days.values().stream().allMatch(stores -> stores.size() <= limit);
        double spread = 0;
        int counted = 0;
        for (List<TerritoryPlace> stores : days.values()) {
            double latitude = stores.stream().mapToDouble(TerritoryPlace::getLatitude).average().orElse(0);
            double longitude = stores.stream().mapToDouble(TerritoryPlace::getLongitude).average().orElse(0);
            for (TerritoryPlace store : stores) {
                spread += meters(store.getLatitude(), store.getLongitude(), latitude, longitude);
                counted++;
            }
        }
        double uneven = 0;
        int busiest = 0;
        for (int[] cycle : minutes.values()) {
            int most = 0;
            int least = Integer.MAX_VALUE;
            for (int day = 0; day < 28; day++) {
                if (day % 7 == 6) {
                    continue;
                }
                most = Math.max(most, cycle[day]);
                least = Math.min(least, cycle[day]);
            }
            uneven += most - least;
            busiest = Math.max(busiest, most);
        }
        return new Measure(feasible, spread / counted / 1000, uneven / minutes.size(), busiest);
    }

    private static int moved(TerritorySolution first, TerritorySolution second) {
        Map<String, String> reps = new HashMap<>();
        Map<String, List<Integer>> slots = new HashMap<>();
        first.getPlaces().forEach(place -> reps.put(place.getId(), place.getRep().id()));
        first.getVisits().forEach(visit -> slots.computeIfAbsent(visit.getPlace().getId(), id -> new ArrayList<>())
                .add(visit.getSlot().index()));
        Map<String, List<Integer>> after = new HashMap<>();
        second.getVisits().forEach(visit -> after.computeIfAbsent(visit.getPlace().getId(), id -> new ArrayList<>())
                .add(visit.getSlot().index()));
        int moved = 0;
        for (TerritoryPlace place : second.getPlaces()) {
            if (!reps.containsKey(place.getId())) {
                continue;
            }
            List<Integer> before = new ArrayList<>(slots.get(place.getId()));
            List<Integer> now = new ArrayList<>(after.get(place.getId()));
            before.sort(null);
            now.sort(null);
            if (!reps.get(place.getId()).equals(place.getRep().id()) || !before.equals(now)) {
                moved++;
            }
        }
        return moved;
    }

    private static double meters(double latitude1, double longitude1, double latitude2, double longitude2) {
        double x = Math.toRadians(longitude2 - longitude1) * Math.cos(Math.toRadians((latitude1 + latitude2) / 2));
        double y = Math.toRadians(latitude2 - latitude1);
        return Math.sqrt(x * x + y * y) * 6_371_008.8;
    }
}
