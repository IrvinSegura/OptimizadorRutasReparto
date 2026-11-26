package com.irvinsegura.routeplanner.planning.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import ai.timefold.solver.core.api.solver.SolverFactory;
import com.irvinsegura.routeplanner.planning.benchmark.SolomonInstance.Measure;
import com.irvinsegura.routeplanner.planning.domain.model.WeightProfile;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutePlan;
import com.irvinsegura.routeplanner.planning.domain.solver.RoutingSolverConfig;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Solves the VRPTW instances of a benchmark set with the product's solver and writes a table against the best known
 * solutions to {@code benchmarks/results/<set>.md}.
 * <p>
 * Not part of the normal build: run it with {@code ./mvnw test -Pbenchmark}, optionally with
 * {@code -Dbenchmark.set=homberger} (default {@code solomon}), {@code -Dbenchmark.seconds=60} (time per instance),
 * {@code -Dbenchmark.instances=C1,R101} (name prefixes), {@code -Dbenchmark.parallel=4} (instances solved at once;
 * each solver uses one thread, so keep it at or below the free cores) and {@code -Dbenchmark.profile=FEWER_VEHICLES}
 * (a weight profile of the product; its table gets the profile in its name).
 */
@Tag("benchmark")
class VrptwBenchmarkTest {

    private static final Path ROOT = Path.of(System.getProperty("benchmark.root", "../benchmarks"));

    private static final Map<String, String> TITLES = Map.of(
            "solomon", "Benchmark VRPTW de Solomon (100 clientes)",
            "homberger", "Benchmark VRPTW de Gehring & Homberger (200 clientes)");

    @Test
    void solveTheInstances() throws Exception {
        String set = System.getProperty("benchmark.set", "solomon").strip().toLowerCase(Locale.ROOT);
        assertThat(TITLES).as("Unknown benchmark set " + set).containsKey(set);
        Path instances = ROOT.resolve(set).resolve("instances");
        assertThat(instances).as("Download the instances first: benchmarks/%s/download.sh", set).isDirectory();
        Duration limit = Duration.ofSeconds(Long.getLong("benchmark.seconds", 60));
        int parallel = Math.max(1, Integer.getInteger("benchmark.parallel", 1));
        List<String> prefixes = List.of(System.getProperty("benchmark.instances", "").split(",")).stream()
                .map(String::strip).filter(prefix -> !prefix.isEmpty()).map(String::toUpperCase).toList();
        Map<String, BestKnown> bestKnown = bestKnown(ROOT.resolve(set).resolve("best-known.csv"));

        List<Path> files;
        try (Stream<Path> listing = Files.list(instances)) {
            files = listing.filter(file -> file.getFileName().toString().toLowerCase().endsWith(".txt"))
                    .filter(file -> prefixes.isEmpty() || prefixes.stream().anyMatch(
                            prefix -> file.getFileName().toString().toUpperCase().startsWith(prefix)))
                    .sorted(Comparator.comparing(file -> naturalKey(file.getFileName().toString())))
                    .toList();
        }
        assertThat(files).as("No instances in " + instances).isNotEmpty();

        List<String> rows = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(parallel)) {
            List<Future<String>> pending = files.stream()
                    .map(file -> pool.submit(() -> solve(file, limit, bestKnown)))
                    .toList();
            for (Future<String> row : pending) {
                rows.add(row.get());
            }
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }

        StringBuilder table = new StringBuilder("""
                # %s

                %s · %s por instancia · %d a la vez · %s · perfil de pesos %s

                Primero la menor cantidad de vehículos y después la menor distancia, como en las mejores soluciones
                conocidas. Las distancias están en unidades euclidianas exactas; el planificador trabaja en milésimas,
                con los tramos redondeados hacia arriba, y el resultado se mide otra vez sin redondear. La brecha es la
                distancia contra la mejor solución conocida; cuando los vehículos difieren compara planes de distinto
                tamaño, así que primero lee los vehículos.

                | Instancia | Vehículos | Distancia | Factible | Vehículos mejor conocida | Distancia mejor conocida | Brecha |
                |---|---:|---:|:-:|---:|---:|---:|
                """.formatted(TITLES.get(set), LocalDate.now(), limit.toSeconds() + " s", parallel,
                Runtime.getRuntime().availableProcessors() + " núcleos", profile()));
        rows.forEach(table::append);
        Path results = ROOT.resolve("results");
        Files.createDirectories(results);
        Files.writeString(results.resolve(resultName(set) + ".md"), table.toString().replace("\r\n", "\n"),
                StandardCharsets.UTF_8);
    }

    private static String solve(Path file, Duration limit, Map<String, BestKnown> bestKnown) {
        SolomonInstance instance;
        try {
            instance = SolomonInstance.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        RoutePlan solved = SolverFactory.<RoutePlan>create(RoutingSolverConfig.create(limit, limit))
                .buildSolver()
                .solve(instance.toRoutePlan(profile()));
        Measure measure = instance.measure(solved);
        String name = instance.name().toUpperCase(Locale.ROOT);
        BestKnown best = bestKnown.get(name);
        return String.format(Locale.ROOT, "| %s | %d | %.2f | %s | %s | %s | %s |%n", name, measure.vehicles(),
                measure.distance(), measure.feasible() ? "sí" : "no (" + measure.unassigned() + " sin asignar)",
                best == null ? "—" : best.vehicles(),
                best == null ? "—" : String.format(Locale.ROOT, "%.2f", best.distance()),
                best == null ? "—" : String.format(Locale.ROOT, "%+.1f %%",
                        (measure.distance() - best.distance()) / best.distance() * 100));
    }

    // BALANCED unless -Dbenchmark.profile names another
    private static WeightProfile profile() {
        return WeightProfile.valueOf(System.getProperty("benchmark.profile", "BALANCED").strip().toUpperCase(Locale.ROOT));
    }

    private static String resultName(String set) {
        WeightProfile profile = profile();
        return profile == WeightProfile.BALANCED ? set : set + "-" + profile.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    // C1_2_10 after C1_2_9: every number padded so the names sort as people read them
    private static String naturalKey(String name) {
        Matcher digits = Pattern.compile("\\d+").matcher(name.toUpperCase(Locale.ROOT));
        StringBuilder key = new StringBuilder();
        while (digits.find()) {
            digits.appendReplacement(key, "%08d".formatted(Long.parseLong(digits.group())));
        }
        return digits.appendTail(key).toString();
    }

    private record BestKnown(int vehicles, double distance) {
    }

    // instance,vehicles,distance: the hierarchical objective (vehicles, then distance)
    private static Map<String, BestKnown> bestKnown(Path csv) throws IOException {
        Map<String, BestKnown> known = new HashMap<>();
        if (!Files.exists(csv)) {
            return known;
        }
        for (String line : Files.readAllLines(csv, StandardCharsets.UTF_8)) {
            String[] fields = line.split(",");
            if (fields.length < 3 || fields[0].equalsIgnoreCase("instance") || line.startsWith("#")) {
                continue;
            }
            known.put(fields[0].strip().toUpperCase(Locale.ROOT),
                    new BestKnown(Integer.parseInt(fields[1].strip()), Double.parseDouble(fields[2].strip())));
        }
        return known;
    }
}
