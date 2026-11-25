package com.irvinsegura.routeplanner.analytics.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.Accuracy;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.DayDemand;
import com.irvinsegura.routeplanner.analytics.domain.model.DemandForecast.History;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * How well the demand forecast guesses tomorrow's orders, on synthetic stores whose habits are known: some order on
 * fixed weekdays, some every so many days, some at random. The backtest the product shows
 * ({@link DemandForecast#backtest}) forecasts each of the last four weeks from the twelve before it and compares with
 * what the stores ordered, against repeating what each store ordered a week before.
 * <p>
 * It says nothing about real customers, whose orders this product has not seen yet: it shows whether the methods
 * find habits that exist, how much noise they stand, and how they fail when there are no habits. Writes
 * {@code benchmarks/results/forecast.md}; run it with {@code ./mvnw test -Pbenchmark -Dtest=ForecastStudyTest}.
 */
@Tag("benchmark")
class ForecastStudyTest {

    private static final Path ROOT = Path.of(System.getProperty("benchmark.root", "../benchmarks"));
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 16);
    private static final int WEEKS = 16;
    private static final int SEEDS = 5;

    /**
     * @param weekday share of stores with weekday habits; {@code intermittent} of stores ordering every so many days;
     *        the rest order at random
     * @param fortnightly of the stores with weekday habits, the share that keeps them every other week
     * @param reliability chance a store keeps its habit on a given occasion
     * @param sizeNoise spread of each order around the store's usual size: 0.2 is about ±20 %
     */
    private record Scenario(String name, String what, double weekday, double intermittent, double reliability,
            double sizeNoise, int stores, double fortnightly) {

        Scenario(String name, String what, double weekday, double intermittent, double reliability, double sizeNoise,
                int stores) {
            this(name, what, weekday, intermittent, reliability, sizeNoise, stores, 0);
        }
    }

    @Test
    void writesTheStudy() throws IOException {
        List<Scenario> scenarios = List.of(
                new Scenario("Habitual", "80 % pide en días fijos, 15 % cada tantos días, 5 % al azar", 0.8, 0.15,
                        0.9, 0.2, 200),
                new Scenario("Irregular", "30 % en días fijos, 50 % cada tantos días, 20 % al azar", 0.3, 0.5, 0.9,
                        0.2, 200),
                new Scenario("Poco confiable", "Como Habitual, pero cumple su costumbre solo 6 de cada 10 veces",
                        0.8, 0.15, 0.6, 0.2, 200),
                new Scenario("Cantidades variables", "Como Habitual, con ±50 % en cada pedido", 0.8, 0.15, 0.9, 0.5,
                        200),
                new Scenario("Sin patrón", "Todas piden al azar, 2 de cada 7 días", 0, 0, 0.9, 0.2, 200),
                new Scenario("Operación chica", "Como Habitual, con 25 tiendas", 0.8, 0.15, 0.9, 0.2, 25),
                new Scenario("Quincenal", "Como Habitual, pero la mitad de las de días fijos pide cada 2 semanas",
                        0.8, 0.15, 0.9, 0.2, 200, 0.5));
        StringBuilder table = new StringBuilder("""
                # Pronóstico de demanda (datos sintéticos)

                %s · %d semillas por escenario · cada día de las últimas 4 semanas se pronostica con las 12
                anteriores, como el recuadro de precisión del panel

                Tiendas simuladas de lunes a sábado durante %d semanas. Las de días fijos piden 1 a 3 días por
                semana (las quincenales, cada 2 semanas); las irregulares, cada 5 a 15 días con ±1 día; las demás, al azar. **Acierto** es de lo que
                sugiere, cuánto se pidió; **cobertura**, de lo que se pidió, cuánto sugirió; **error** es la cantidad
                que falta o sobra entre la pedida (WAPE), comparada con repetir lo que cada tienda pidió una semana
                antes. No sustituye la medición con pedidos reales.

                | Escenario | Cómo piden | Acierto | Cobertura | Error | Error repitiendo la semana pasada |
                |---|---|---:|---:|---:|---:|
                """.formatted(LocalDate.now(), SEEDS, WEEKS));
        List<double[]> habitual = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            double precision = 0;
            double recall = 0;
            double wape = 0;
            double naive = 0;
            for (int seed = 1; seed <= SEEDS; seed++) {
                Accuracy accuracy = run(scenario, new Random(seed * 7919L + scenario.name().hashCode()));
                precision += accuracy.precision() == null ? 0 : accuracy.precision();
                recall += accuracy.recall();
                wape += accuracy.wape();
                naive += accuracy.naiveWape();
            }
            precision /= SEEDS;
            recall /= SEEDS;
            wape /= SEEDS;
            naive /= SEEDS;
            table.append("| %s | %s | %s | %s | %s | %s |%n".formatted(scenario.name(), scenario.what(),
                    percent(precision), percent(recall), percent(wape), percent(naive)));
            if (scenario.weekday() >= 0.8 && scenario.reliability() >= 0.9) {
                habitual.add(new double[] {precision, wape, naive});
            }
        }
        Path results = ROOT.resolve("results");
        Files.createDirectories(results);
        Files.writeString(results.resolve("forecast.md"), table.toString().replace("\r\n", "\n"),
                StandardCharsets.UTF_8);
        // Where most stores keep habits, it finds them and beats repeating last week
        assertThat(habitual).isNotEmpty().allSatisfy(result -> {
            assertThat(result[0]).isGreaterThan(0.75);
            assertThat(result[1]).isLessThan(result[2]);
        });
    }

    private static Accuracy run(Scenario scenario, Random random) {
        LocalDate start = TODAY.minusWeeks(WEEKS);
        List<History> histories = new ArrayList<>();
        for (int store = 0; store < scenario.stores(); store++) {
            double kind = random.nextDouble();
            long usual = 5 + random.nextInt(40);
            List<DayDemand> days = new ArrayList<>();
            if (kind < scenario.weekday()) {
                List<DayOfWeek> habits = new ArrayList<>(List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
                        DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY));
                java.util.Collections.shuffle(habits, random);
                List<DayOfWeek> mine = habits.subList(0, 1 + random.nextInt(3));
                // Drawn only when the scenario has them, so the others see the same stores
                boolean everyOtherWeek = scenario.fortnightly() > 0 && random.nextDouble() < scenario.fortnightly();
                int parity = everyOtherWeek ? random.nextInt(2) : 0;
                for (LocalDate date = start; date.isBefore(TODAY); date = date.plusDays(1)) {
                    boolean itsWeek = !everyOtherWeek
                            || java.time.temporal.ChronoUnit.WEEKS.between(start, date) % 2 == parity;
                    if (itsWeek && mine.contains(date.getDayOfWeek()) && random.nextDouble() < scenario.reliability()) {
                        days.add(order(date, usual, scenario, random));
                    }
                }
            } else if (kind < scenario.weekday() + scenario.intermittent()) {
                int interval = 5 + random.nextInt(11);
                LocalDate date = start.plusDays(random.nextInt(interval));
                while (date.isBefore(TODAY)) {
                    if (date.getDayOfWeek() != DayOfWeek.SUNDAY && random.nextDouble() < scenario.reliability()) {
                        days.add(order(date, usual, scenario, random));
                    }
                    date = date.plusDays(interval - 1 + random.nextInt(3));
                }
            } else {
                for (LocalDate date = start; date.isBefore(TODAY); date = date.plusDays(1)) {
                    if (date.getDayOfWeek() != DayOfWeek.SUNDAY && random.nextDouble() < 2 / 7.0) {
                        days.add(order(date, usual, scenario, random));
                    }
                }
            }
            histories.add(new History(UUID.randomUUID(), UUID.randomUUID(), days));
        }
        return DemandForecast.backtest(histories, TODAY.minusDays(28), TODAY.minusDays(1), 0);
    }

    private static DayDemand order(LocalDate date, long usual, Scenario scenario, Random random) {
        double factor = 1 + scenario.sizeNoise() * (2 * random.nextDouble() - 1);
        return new DayDemand(date, new long[] {Math.max(1, Math.round(usual * factor))});
    }

    private static String percent(double share) {
        return String.format(Locale.ROOT, "%.0f %%", share * 100);
    }
}
