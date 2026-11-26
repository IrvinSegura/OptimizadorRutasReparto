package com.irvinsegura.routeplanner.sales.domain.solver;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static org.assertj.core.api.Assertions.assertThat;

import ai.timefold.solver.core.api.solver.SolverFactory;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution.TerritoryLimits;
import java.time.DayOfWeek;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Two neighborhoods 8 km apart, each with a rep who lives there, and stores of every frequency: the solver should give
 * each rep their own neighborhood, keep every day under the limit and spread the work evenly.
 */
class TerritorySolverTest {

    @Test
    void eachRepGetsTheirNeighborhoodWithEvenDays() {
        Set<DayOfWeek> week = EnumSet.range(MONDAY, SATURDAY);
        TerritoryRep west = new TerritoryRep("west", week, 19.40, -99.20);
        TerritoryRep east = new TerritoryRep("east", week, 19.40, -99.12);
        Random random = new Random(7);
        List<TerritoryPlace> places = new ArrayList<>();
        List<TerritoryVisit> visits = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            double centre = i % 2 == 0 ? -99.20 : -99.12;
            VisitFrequency frequency = i % 5 == 0 ? VisitFrequency.FORTNIGHTLY
                    : i % 7 == 0 ? VisitFrequency.FOUR_WEEKLY : VisitFrequency.WEEKLY;
            int perWeek = frequency == VisitFrequency.WEEKLY && i % 6 == 1 ? 2 : 1;
            TerritoryPlace place = new TerritoryPlace("p" + i, 19.40 + (random.nextDouble() - 0.5) * 0.02,
                    centre + (random.nextDouble() - 0.5) * 0.02, 10, frequency, perWeek, null, List.of(west, east));
            places.add(place);
            for (int v = 0; v < perWeek; v++) {
                visits.add(new TerritoryVisit(place.getId() + "-" + v, place, frequency.slots(week), null));
            }
        }
        TerritorySolution problem = new TerritorySolution(List.of(west, east), places, visits,
                new TerritoryLimits(12));

        TerritorySolution solved = SolverFactory.<TerritorySolution>create(
                        TerritorySolverConfig.create(Duration.ofSeconds(8)))
                .buildSolver()
                .solve(problem);

        assertThat(solved.getScore().isFeasible()).isTrue();
        for (TerritoryPlace place : solved.getPlaces()) {
            String expected = place.getLongitude() < -99.16 ? "west" : "east";
            assertThat(place.getRep().id()).as(place.getId()).isEqualTo(expected);
        }
        // Visits of each rep on each of the 24 working days of the cycle
        Map<String, int[]> load = new HashMap<>();
        for (TerritoryVisit visit : solved.getVisits()) {
            int[] days = load.computeIfAbsent(visit.getPlace().getRep().id(), rep -> new int[28]);
            visit.cycleDays().forEach(day -> days[day]++);
        }
        for (int[] days : load.values()) {
            List<Integer> working = new ArrayList<>();
            for (int day = 0; day < 28; day++) {
                if (day % 7 != 6) {
                    working.add(days[day]);
                }
            }
            int most = working.stream().mapToInt(Integer::intValue).max().orElseThrow();
            int least = working.stream().mapToInt(Integer::intValue).min().orElseThrow();
            assertThat(most - least).as("busiest and quietest day " + working).isLessThanOrEqualTo(2);
        }
        // Stores visited twice a week get two different days, at least two apart
        Map<TerritoryPlace, List<Slot>> twice = solved.getVisits().stream()
                .filter(visit -> visit.getPlace().getVisitsPerWeek() == 2)
                .collect(Collectors.groupingBy(TerritoryVisit::getPlace,
                        Collectors.mapping(TerritoryVisit::getSlot, Collectors.toList())));
        assertThat(twice).isNotEmpty();
        twice.forEach((place, slots) -> {
            int apart = Math.abs(slots.get(0).day().getValue() - slots.get(1).day().getValue());
            assertThat(Math.min(apart, 7 - apart)).as(place.getId()).isGreaterThanOrEqualTo(2);
        });
    }
}
