package com.irvinsegura.routeplanner.sales.domain.solver;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency;
import java.util.List;

/**
 * A store's location and the sales rep the solver gives it to. Every visit of the store goes with the same rep, so
 * the rep is chosen here once and the days on each {@link TerritoryVisit}.
 */
@PlanningEntity
public class TerritoryPlace {

    @PlanningId
    private String id;
    private double latitude;
    private double longitude;
    private int visitMinutes;
    private VisitFrequency frequency;
    private int visitsPerWeek;
    /** Who visits it now, to keep stores with the rep they know; null if nobody does yet. */
    private String currentRepId;
    /** The reps it may go to: those who work on at least one of its days. */
    private List<TerritoryRep> candidateReps;

    @PlanningVariable(valueRangeProviderRefs = "candidateReps")
    private TerritoryRep rep;

    // For the solver's cloning
    TerritoryPlace() {
    }

    public TerritoryPlace(String id, double latitude, double longitude, int visitMinutes, VisitFrequency frequency,
            int visitsPerWeek, String currentRepId, List<TerritoryRep> candidateReps) {
        this.id = id;
        this.latitude = latitude;
        this.longitude = longitude;
        this.visitMinutes = visitMinutes;
        this.frequency = frequency;
        this.visitsPerWeek = visitsPerWeek;
        this.currentRepId = currentRepId;
        this.candidateReps = List.copyOf(candidateReps);
    }

    // Per store, also because Timefold's swap moves fail when one entity class has its own value range and the
    // other takes it from the solution
    @ValueRangeProvider(id = "candidateReps")
    public List<TerritoryRep> getCandidateReps() {
        return candidateReps;
    }

    /** Given to someone else than the rep who visits it now. */
    public boolean isMovedFromItsRep() {
        return currentRepId != null && rep != null && !currentRepId.equals(rep.id());
    }

    /** Straight-line meters from the rep's home; 0 when the rep has none. */
    public long metersFromRepHome() {
        if (rep == null || !rep.hasHome()) {
            return 0;
        }
        return Math.round(TerritoryConstraintProvider.meters(latitude, longitude, rep.homeLatitude(),
                rep.homeLongitude()));
    }

    public String getId() {
        return id;
    }

    public double getLatitude() {
        return latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public int getVisitMinutes() {
        return visitMinutes;
    }

    public VisitFrequency getFrequency() {
        return frequency;
    }

    public int getVisitsPerWeek() {
        return visitsPerWeek;
    }

    public String getCurrentRepId() {
        return currentRepId;
    }

    public TerritoryRep getRep() {
        return rep;
    }

    public void setRep(TerritoryRep rep) {
        this.rep = rep;
    }

    @Override
    public String toString() {
        return id;
    }
}
