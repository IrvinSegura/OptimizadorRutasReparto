package com.irvinsegura.routeplanner.analytics.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.Backtest;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.LegObservation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * How much the learned traffic factors improve the first ETA, on simulated operations where the truth is known:
 * trucks drive with a traffic pattern the routing engine does not see, and the backtest the product shows
 * ({@link TrafficLearning#backtest}) learns from six weeks and replays the last two with and without the factors.
 * <p>
 * It says nothing about a real city; that before and after comes from real operation. What it shows is whether the
 * method finds a pattern that exists, how much it gains with noise like a real street's, and that it does not make
 * the ETA worse when there is no pattern. Writes {@code benchmarks/results/eta.md}; run it with
 * {@code ./mvnw test -Pbenchmark -Dtest=EtaStudyTest}.
 */
@Tag("benchmark")
class EtaStudyTest {

    private static final Path ROOT = Path.of(System.getProperty("benchmark.root", "../benchmarks"));
    private static final ZoneId ZONE = ZoneId.of("America/Mexico_City");
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 11, 7);
    private static final int SEEDS = 5;

    /** How much longer than the engine a truck really takes, by day and hour of the day (fractional). */
    private interface Truth {
        double factor(DayOfWeek day, double hour, LocalDate date);
    }

    /**
     * @param noise spread of each leg around the pattern (log-normal sigma): 0.25 is about ±25 %
     */
    private record Scenario(String name, String what, Truth truth, double noise, int trucks, int stops) {
    }

    // Morning and evening rush, a smaller one at lunch; the engine is a little optimistic all day. Saturdays are
    // lighter and peak at noon
    private static double rush(DayOfWeek day, double hour) {
        if (day == DayOfWeek.SATURDAY) {
            return 1.05 + bump(hour, 12, 1.5, 0.25);
        }
        return 1.12 + bump(hour, 8, 1.0, 0.55) + bump(hour, 14, 1.0, 0.2) + bump(hour, 18.5, 1.2, 0.6);
    }

    private static double bump(double hour, double center, double width, double height) {
        double away = (hour - center) / width;
        return height * Math.exp(-away * away / 2);
    }

    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("Hora pico", "Picos a las 8:00, 14:00 y 18:30; el motor se queda corto todo el día",
                    (day, hour, date) -> rush(day, hour), 0.25, 20, 12),
            new Scenario("Motor optimista", "Todo tarda 30 % más que el motor, sin horas pico",
                    (day, hour, date) -> 1.3, 0.25, 20, 12),
            new Scenario("Sin patrón", "El motor acierta en promedio; solo hay ruido",
                    (day, hour, date) -> 1.0, 0.25, 20, 12),
            new Scenario("Calles muy variables", "Hora pico con el doble de ruido por tramo",
                    (day, hour, date) -> rush(day, hour), 0.5, 20, 12),
            new Scenario("Cambio de temporada", "Hora pico, y las 2 últimas semanas todo 15 % más lento",
                    (day, hour, date) -> rush(day, hour) * (date.isAfter(LAST_DAY.minusDays(14)) ? 1.15 : 1.0),
                    0.25, 20, 12),
            new Scenario("Operación chica", "Hora pico con 3 camiones de 8 paradas",
                    (day, hour, date) -> rush(day, hour), 0.25, 3, 8));

    @Test
    void measureTheEtaBeforeAndAfter() throws IOException {
        StringBuilder table = new StringBuilder("""
                # Precisión de la ETA con factores de tráfico aprendidos (simulación)

                %s · %d semillas por escenario · aprende de 6 semanas y prueba en las 2 siguientes, como el antes y
                el después de la pantalla Resultados

                Operaciones simuladas de lunes a sábado, con salidas entre 7:00 y 8:30, tramos de 3 a 40 min según el
                motor, tiempo de servicio real ±30 %% del planeado y un 3 %% de tramos con un desvío largo (se
                descartan como en el producto). El error es el promedio, en minutos, entre la llegada real a cada
                parada y la que se calcula al salir la ruta. No sustituye la medición con operación real.

                | Escenario | Qué pasa en la calle | Error de tramo antes → después | Error de ETA antes → después | Mejora |
                |---|---|---:|---:|---:|
                """.formatted(LocalDate.now(), SEEDS));
        for (Scenario scenario : SCENARIOS) {
            double legBefore = 0;
            double legAfter = 0;
            double etaBefore = 0;
            double etaAfter = 0;
            for (int seed = 1; seed <= SEEDS; seed++) {
                List<LegObservation> legs = simulate(scenario, new Random(seed * 7_919L + scenario.name().hashCode()));
                Backtest test = TrafficLearning.backtest(legs, LAST_DAY.minusDays(TrafficLearning.LEARN_DAYS - 1L),
                        LAST_DAY, ZONE).orElseThrow();
                legBefore += test.legErrorBefore() / SEEDS;
                legAfter += test.legErrorAfter() / SEEDS;
                etaBefore += test.etaErrorBefore() / SEEDS;
                etaAfter += test.etaErrorAfter() / SEEDS;
            }
            table.append(String.format(Locale.ROOT, "| %s | %s | %.1f → %.1f | %.1f → %.1f | %+.0f %% |%n",
                    scenario.name(), scenario.what(), legBefore / 60, legAfter / 60, etaBefore / 60, etaAfter / 60,
                    (1 - etaAfter / etaBefore) * 100));
            if (scenario.name().equals("Sin patrón")) {
                // With nothing to learn, the factors stay near 1 and must not make the estimate worse
                assertThat(etaAfter).isLessThanOrEqualTo(etaBefore * 1.03);
            } else if (scenario.noise() <= 0.25) {
                assertThat(etaAfter).isLessThan(etaBefore);
            }
        }
        Path results = ROOT.resolve("results");
        Files.createDirectories(results);
        Files.writeString(results.resolve("eta.md"), table.toString().replace("\r\n", "\n"), StandardCharsets.UTF_8);
    }

    /** The legs of the 56 days, as the product keeps them from finished routes. */
    private static List<LegObservation> simulate(Scenario scenario, Random random) {
        List<LegObservation> legs = new ArrayList<>();
        for (LocalDate date = LAST_DAY.minusDays(TrafficLearning.LEARN_DAYS - 1L); !date.isAfter(LAST_DAY);
                date = date.plusDays(1)) {
            if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }
            int trucks = date.getDayOfWeek() == DayOfWeek.SATURDAY ? Math.max(1, scenario.trucks() / 2)
                    : scenario.trucks();
            for (int truck = 0; truck < trucks; truck++) {
                legs.addAll(route(scenario, date, random));
            }
        }
        return legs;
    }

    private static List<LegObservation> route(Scenario scenario, LocalDate date, Random random) {
        UUID routeId = new UUID(random.nextLong(), random.nextLong());
        Instant clock = date.atTime(7, 0).atZone(ZONE).toInstant().plusSeconds(random.nextInt(90 * 60));
        List<LegObservation> legs = new ArrayList<>();
        for (int stop = 0; stop < scenario.stops(); stop++) {
            int estimated = (int) Math.clamp(Math.exp(Math.log(12 * 60) + 0.6 * random.nextGaussian()), 180, 2_400);
            double hour = clock.atZone(ZONE).toLocalTime().toSecondOfDay() / 3600.0;
            double factor = scenario.truth().factor(date.getDayOfWeek(), hour, date);
            double noise = Math.exp(scenario.noise() * random.nextGaussian() - scenario.noise() * scenario.noise() / 2);
            double actual = estimated * factor * noise;
            if (random.nextDouble() < 0.03) {
                actual *= 2 + 3 * random.nextDouble();
            }
            Instant arrived = clock.plusSeconds(Math.round(actual));
            int service = 5 * 60 + random.nextInt(10 * 60);
            legs.add(new LegObservation(new UUID(random.nextLong(), random.nextLong()), routeId, date, clock, arrived,
                    estimated, (int) Math.round(actual), service));
            DoubleUnaryOperator serviceNoise = planned -> planned * Math.exp(0.3 * random.nextGaussian() - 0.045);
            clock = arrived.plusSeconds(Math.round(serviceNoise.applyAsDouble(service)));
        }
        return legs;
    }
}
