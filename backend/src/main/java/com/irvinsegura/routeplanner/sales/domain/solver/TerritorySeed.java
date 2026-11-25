package com.irvinsegura.routeplanner.sales.domain.solver;

import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A first territory to start the solver from when nobody has one yet: the map cut into slices around its center, one
 * per rep, and each slice cut the same way into the rep's days. It is what a planner would draw by hand. Starting
 * from it, the solver only has to polish; building a city of hundreds of stores from nothing, it picks each store's
 * rep before it knows the days and spends the time undoing that.
 */
public final class TerritorySeed {

    private TerritorySeed() {
    }

    /**
     * Gives every store a rep and every visit a day, unless some store already has a rep: then the current territory
     * is the start and the solver places the new stores itself.
     */
    public static void sweep(TerritorySolution solution) {
        List<TerritoryPlace> places = solution.getPlaces();
        List<TerritoryRep> reps = solution.getReps().stream()
                .filter(rep -> !rep.workingDays().isEmpty())
                .sorted(Comparator.comparing(TerritoryRep::id))
                .toList();
        if (places.isEmpty() || reps.isEmpty() || places.stream().anyMatch(place -> place.getRep() != null)) {
            return;
        }
        Map<TerritoryRep, List<TerritoryPlace>> slices = slices(places, reps);
        Map<TerritoryPlace, List<TerritoryVisit>> visitsOf = new HashMap<>();
        solution.getVisits().forEach(visit -> visitsOf.computeIfAbsent(visit.getPlace(), key -> new ArrayList<>())
                .add(visit));
        slices.forEach((rep, slice) -> days(rep, slice, visitsOf));
    }

    // Each rep gets a share of the cycle's visits in proportion to the days they work
    private static Map<TerritoryRep, List<TerritoryPlace>> slices(List<TerritoryPlace> places,
            List<TerritoryRep> byId) {
        List<TerritoryPlace> byAngle = byAngle(places);
        Center center = Center.of(places);
        double start = center.angle(byAngle.getFirst().getLatitude(), byAngle.getFirst().getLongitude());
        // In the same turn as the stores, so each rep's slice is the one toward their depot
        List<TerritoryRep> reps = byId.stream().allMatch(TerritoryRep::hasHome)
                ? byId.stream().sorted(Comparator.comparingDouble((TerritoryRep rep) ->
                        turn(center.angle(rep.homeLatitude(), rep.homeLongitude()) - start)))
                        .toList()
                : byId;
        double total = byAngle.stream().mapToDouble(TerritorySeed::weight).sum();
        double days = reps.stream().mapToInt(rep -> rep.workingDays().size()).sum();
        Map<TerritoryRep, List<TerritoryPlace>> slices = new LinkedHashMap<>();
        double running = 0;
        int index = 0;
        double end = total * reps.getFirst().workingDays().size() / days;
        for (TerritoryPlace place : byAngle) {
            while (running >= end && index < reps.size() - 1) {
                index++;
                end += total * reps.get(index).workingDays().size() / days;
            }
            running += weight(place);
            TerritoryRep rep = reps.get(index);
            if (!place.getCandidateReps().contains(rep)) {
                // A store this rep cannot visit enough times is left for the solver
                continue;
            }
            place.setRep(rep);
            slices.computeIfAbsent(rep, key -> new ArrayList<>()).add(place);
        }
        return slices;
    }

    private static void days(TerritoryRep rep, List<TerritoryPlace> slice,
            Map<TerritoryPlace, List<TerritoryVisit>> visitsOf) {
        List<DayOfWeek> days = rep.workingDays().stream().sorted().toList();
        List<TerritoryPlace> byAngle = byAngle(slice);
        double perDay = byAngle.stream().mapToDouble(TerritorySeed::weight).sum() / days.size();
        double running = 0;
        // Fortnightly and four-weekly stores of a day take turns over the weeks, so each week carries some
        Map<String, Integer> turns = new HashMap<>();
        for (TerritoryPlace place : byAngle) {
            int day = Math.min(days.size() - 1, (int) (running / perDay));
            running += weight(place);
            List<TerritoryVisit> visits = visitsOf.getOrDefault(place, List.of());
            int everyWeeks = place.getFrequency().everyWeeks();
            int week = turns.merge(day + "/" + everyWeeks, 1, Integer::sum) % everyWeeks;
            Set<DayOfWeek> taken = EnumSet.noneOf(DayOfWeek.class);
            for (int i = 0; i < visits.size(); i++) {
                // Two visits a week go half the week apart: Monday and Thursday
                DayOfWeek wanted = days.get((day + i * days.size() / visits.size()) % days.size());
                Slot slot = closest(visits.get(i), rep, week, wanted, taken);
                if (slot != null) {
                    visits.get(i).setSlot(slot);
                    taken.add(slot.day());
                }
            }
        }
    }

    // The allowed slot nearest the wanted day, on the wanted week when it can, on a day the rep works
    private static Slot closest(TerritoryVisit visit, TerritoryRep rep, int week, DayOfWeek wanted,
            Set<DayOfWeek> taken) {
        return visit.getAllowedSlots().stream()
                .filter(slot -> rep.worksOn(slot.day()) && !taken.contains(slot.day()))
                .min(Comparator.<Slot>comparingInt(slot -> slot.week() == week ? 0 : 1)
                        .thenComparingInt(slot -> Math.abs(slot.day().getValue() - wanted.getValue()))
                        .thenComparingInt(Slot::index))
                .orElse(null);
    }

    // Around the center, starting after the widest empty angle so no neighborhood is cut where the turn begins
    private static List<TerritoryPlace> byAngle(List<TerritoryPlace> places) {
        Center center = Center.of(places);
        Map<TerritoryPlace, Double> angles = new HashMap<>();
        places.forEach(place -> angles.put(place, center.angle(place.getLatitude(), place.getLongitude())));
        List<TerritoryPlace> sorted = new ArrayList<>(places);
        sorted.sort(Comparator.<TerritoryPlace>comparingDouble(angles::get).thenComparing(TerritoryPlace::getId));
        int start = 0;
        double widest = angles.get(sorted.getFirst()) + 2 * Math.PI - angles.get(sorted.getLast());
        for (int i = 1; i < sorted.size(); i++) {
            double gap = angles.get(sorted.get(i)) - angles.get(sorted.get(i - 1));
            if (gap > widest) {
                widest = gap;
                start = i;
            }
        }
        List<TerritoryPlace> turned = new ArrayList<>(sorted.subList(start, sorted.size()));
        turned.addAll(sorted.subList(0, start));
        return turned;
    }

    // An angle as a share of a full turn from 0 to 2π
    private static double turn(double angle) {
        double turned = angle % (2 * Math.PI);
        return turned < 0 ? turned + 2 * Math.PI : turned;
    }

    // Visits over the four-week cycle
    private static double weight(TerritoryPlace place) {
        return place.getVisitsPerWeek() * 4.0 / place.getFrequency().everyWeeks();
    }

    private record Center(double latitude, double longitude, double scale) {

        static Center of(List<TerritoryPlace> places) {
            double latitude = places.stream().mapToDouble(TerritoryPlace::getLatitude).average().orElse(0);
            double longitude = places.stream().mapToDouble(TerritoryPlace::getLongitude).average().orElse(0);
            return new Center(latitude, longitude, Math.cos(Math.toRadians(latitude)));
        }

        double angle(double pointLatitude, double pointLongitude) {
            return Math.atan2(pointLatitude - latitude, (pointLongitude - longitude) * scale);
        }
    }
}
