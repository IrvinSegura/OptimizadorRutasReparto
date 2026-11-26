package com.irvinsegura.routeplanner.sales.domain.solver;

import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import com.irvinsegura.routeplanner.sales.domain.solver.TerritorySolution.TerritoryLimits;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class TerritorySeedTest {

    private static final Set<DayOfWeek> WEEK = EnumSet.range(MONDAY, SATURDAY);

    private final TerritoryRep west = new TerritoryRep("west", WEEK, 19.40, -99.20);
    private final TerritoryRep east = new TerritoryRep("east", EnumSet.of(MONDAY, TUESDAY, WEDNESDAY), 19.40, -99.12);

    @Test
    void givesEachRepOneNeighborhoodAndEachVisitADayTheyWork() {
        TerritorySolution problem = twoNeighborhoods();

        TerritorySeed.sweep(problem);

        // Twice the days, so the western rep also takes some of the eastern stores; never the other way round
        assertThat(problem.getPlaces()).allSatisfy(place -> assertThat(place.getRep()).isNotNull());
        assertThat(problem.getPlaces().stream().filter(place -> place.getLongitude() < -99.16))
                .allSatisfy(place -> assertThat(place.getRep()).isEqualTo(west));
        assertThat(problem.getVisits()).allSatisfy(visit -> {
            assertThat(visit.getSlot()).isNotNull();
            assertThat(visit.getAllowedSlots()).contains(visit.getSlot());
            assertThat(visit.getPlace().getRep().worksOn(visit.getSlot().day())).isTrue();
        });
        Map<TerritoryPlace, List<DayOfWeek>> days = problem.getVisits().stream().collect(Collectors.groupingBy(
                TerritoryVisit::getPlace, Collectors.mapping(visit -> visit.getSlot().day(), Collectors.toList())));
        assertThat(days.values()).allSatisfy(list -> assertThat(list).doesNotHaveDuplicates());
        long westPlaces = problem.getPlaces().stream().filter(place -> place.getRep() == west).count();
        assertThat(westPlaces).isBetween(35L, 45L);
    }

    @Test
    void leavesACurrentTerritoryToTheSolver() {
        TerritorySolution problem = twoNeighborhoods();
        problem.getPlaces().getFirst().setRep(east);

        TerritorySeed.sweep(problem);

        assertThat(problem.getPlaces().stream().filter(place -> place.getRep() != null)).hasSize(1);
        assertThat(problem.getVisits()).allSatisfy(visit -> assertThat(visit.getSlot()).isNull());
    }

    private TerritorySolution twoNeighborhoods() {
        Random random = new Random(3);
        List<TerritoryPlace> places = new ArrayList<>();
        List<TerritoryVisit> visits = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            double centre = i % 2 == 0 ? -99.20 : -99.12;
            VisitFrequency frequency = i % 5 == 0 ? VisitFrequency.FORTNIGHTLY : VisitFrequency.WEEKLY;
            int perWeek = frequency == VisitFrequency.WEEKLY && i % 6 == 1 ? 2 : 1;
            TerritoryPlace place = new TerritoryPlace("p" + i, 19.40 + (random.nextDouble() - 0.5) * 0.02,
                    centre + (random.nextDouble() - 0.5) * 0.02, 10, frequency, perWeek, null, List.of(west, east));
            places.add(place);
            List<Slot> allowed = frequency.slots(WEEK.stream().sorted().toList());
            for (int v = 0; v < perWeek; v++) {
                visits.add(new TerritoryVisit(place.getId() + "-" + v, place, allowed, null));
            }
        }
        return new TerritorySolution(List.of(west, east), places, visits, new TerritoryLimits(20));
    }
}
