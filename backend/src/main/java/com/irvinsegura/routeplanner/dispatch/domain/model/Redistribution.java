package com.irvinsegura.routeplanner.dispatch.domain.model;

import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Placement;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.RouteState;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Travel;
import com.irvinsegura.routeplanner.dispatch.domain.model.Insertion.Visit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hands the stops of a vehicle that cannot go on (a breakdown, an accident) to the other routes of the day. Each stop
 * goes where it fits without breaking a rule: no stop late, the new one included, within capacity, back within the
 * shift and the workday. Among the stops still to place, the one that would lose the most by waiting goes first
 * (regret insertion): a stop with a single good route takes it before a stop that fits anywhere fills it. A stop that
 * fits nowhere stays where it is for the dispatcher to decide (another vehicle, another day).
 */
public final class Redistribution {

    private Redistribution() {
    }

    /**
     * A route that can receive stops.
     *
     * @param allowed for each stop to place, by id, whether this vehicle can take it (skills); missing means yes
     */
    public record Target(RouteState state, Map<UUID, Boolean> allowed) {

        boolean takes(Visit visit) {
            return allowed.getOrDefault(visit.stopId(), true);
        }
    }

    /**
     * Why a stop found no route: the rule its best place on any route still breaks, or that no route can take it.
     */
    public enum Blocker {
        NO_ROUTES, SKILLS, LATE, MAKES_OTHERS_LATE, CAPACITY, SHIFT, WORKDAY
    }

    /**
     * @param orders for each target, in the order given, the stops ahead with the received ones in their places
     * @param receivedBy for each stop placed, the index of the target that takes it
     * @param left the stops that fit nowhere, with why, in the order given
     */
    public record Result(List<List<Visit>> orders, Map<UUID, Integer> receivedBy, Map<UUID, Blocker> left) {

        public Result {
            orders = orders.stream().map(List::copyOf).toList();
            receivedBy = Map.copyOf(receivedBy);
            left = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(left));
        }
    }

    public static Result distribute(List<Target> targets, List<Visit> moving, Travel travel) {
        List<RouteState> states = new ArrayList<>(targets.stream().map(Target::state).toList());
        List<Visit> remaining = new ArrayList<>(moving);
        Map<UUID, Integer> receivedBy = new LinkedHashMap<>();
        Map<UUID, Blocker> left = new LinkedHashMap<>();
        while (!remaining.isEmpty()) {
            Visit chosen = null;
            int chosenTarget = -1;
            Placement chosenPlacement = null;
            long chosenRegret = Long.MIN_VALUE;
            List<Visit> stuck = new ArrayList<>();
            for (Visit visit : remaining) {
                Placement best = null;
                int bestTarget = -1;
                long secondCost = Long.MAX_VALUE;
                for (int t = 0; t < states.size(); t++) {
                    if (!targets.get(t).takes(visit)) {
                        continue;
                    }
                    Placement placement = Insertion.placements(states.get(t), visit, travel).getFirst();
                    if (placement.problems() > 0) {
                        continue;
                    }
                    if (best == null || cost(placement) < cost(best)) {
                        if (best != null) {
                            secondCost = cost(best);
                        }
                        best = placement;
                        bestTarget = t;
                    } else {
                        secondCost = Math.min(secondCost, cost(placement));
                    }
                }
                if (best == null) {
                    stuck.add(visit);
                    continue;
                }
                // A stop with one good route left has the most to lose: it goes first
                long regret = secondCost == Long.MAX_VALUE ? Long.MAX_VALUE : secondCost - cost(best);
                if (chosen == null || regret > chosenRegret
                        || (regret == chosenRegret && cost(best) < cost(chosenPlacement))) {
                    chosen = visit;
                    chosenTarget = bestTarget;
                    chosenPlacement = best;
                    chosenRegret = regret;
                }
            }
            for (Visit visit : stuck) {
                left.put(visit.stopId(), blocker(targets, states, visit, travel));
                remaining.remove(visit);
            }
            if (chosen == null) {
                break;
            }
            states.set(chosenTarget, receive(states.get(chosenTarget), chosen, chosenPlacement.index()));
            receivedBy.put(chosen.stopId(), chosenTarget);
            remaining.remove(chosen);
        }
        return new Result(states.stream().map(RouteState::ahead).toList(), receivedBy, left);
    }

    // Time the route gets longer, then distance: a minute weighs as much as a kilometer
    private static long cost(Placement placement) {
        return placement.addedSeconds() * 1_000 / 60 + placement.addedMeters();
    }

    private static RouteState receive(RouteState state, Visit visit, int index) {
        List<Visit> ahead = new ArrayList<>(state.ahead());
        ahead.add(index, visit);
        List<Visit> loaded = new ArrayList<>(state.loadedStops());
        loaded.add(visit);
        return new RouteState(state.depotPoint(), state.startPoint(), state.startsAt(), state.leftAt(), ahead, loaded,
                state.lastSequence(), state.capacity(), state.endsAt(), state.maxWorkSeconds(),
                state.toleranceSeconds());
    }

    // The rule the stop's best place still breaks on the routes that could take it
    private static Blocker blocker(List<Target> targets, List<RouteState> states, Visit visit, Travel travel) {
        Placement best = null;
        boolean anyAllowed = false;
        for (int t = 0; t < states.size(); t++) {
            if (!targets.get(t).takes(visit)) {
                continue;
            }
            anyAllowed = true;
            Placement placement = Insertion.placements(states.get(t), visit, travel).getFirst();
            if (best == null || placement.problems() < best.problems()
                    || (placement.problems() == best.problems() && cost(placement) < cost(best))) {
                best = placement;
            }
        }
        if (states.isEmpty()) {
            return Blocker.NO_ROUTES;
        }
        if (!anyAllowed) {
            return Blocker.SKILLS;
        }
        if (best.overCapacity()) {
            return Blocker.CAPACITY;
        }
        if (best.newLate() > 0) {
            return Blocker.LATE;
        }
        if (best.madeLate() > 0) {
            return Blocker.MAKES_OTHERS_LATE;
        }
        return best.overShiftSeconds() > 0 ? Blocker.SHIFT : Blocker.WORKDAY;
    }
}
