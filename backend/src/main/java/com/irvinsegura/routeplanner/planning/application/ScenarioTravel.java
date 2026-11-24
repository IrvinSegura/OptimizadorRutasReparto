package com.irvinsegura.routeplanner.planning.application;

import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.planning.domain.model.PlanAssembler;
import com.irvinsegura.routeplanner.planning.domain.model.ScenarioProblem;
import com.irvinsegura.routeplanner.planning.domain.solver.TravelTimes;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import java.time.LocalDate;
import java.util.List;

/**
 * Travel times between a scenario's places, in the order the solver indexes them, with the organization's traffic
 * for that kind of day while it is on.
 */
final class ScenarioTravel {

    private ScenarioTravel() {
    }

    static TravelTimes of(TravelMatrixProvider travel, TrafficProfiles traffic, ScenarioProblem problem,
            LocalDate serviceDate) {
        List<GeoPoint> places = PlanAssembler.places(problem).stream()
                .map(place -> new GeoPoint(place[0], place[1]))
                .toList();
        TravelMatrix matrix = travel.matrix(places);
        TrafficProfile profile = traffic.active();
        return new TravelTimes(matrix.seconds(), matrix.meters(),
                profile.neutral() ? null : profile.hourly(serviceDate.getDayOfWeek()));
    }
}
