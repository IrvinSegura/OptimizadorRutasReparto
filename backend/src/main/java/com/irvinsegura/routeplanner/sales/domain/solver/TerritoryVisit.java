package com.irvinsegura.routeplanner.sales.domain.solver;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;
import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import java.util.List;

/**
 * One of a store's visits in a round of its frequency, and the day of the cycle the solver puts it on. A store
 * visited twice a week has two.
 */
@PlanningEntity
public class TerritoryVisit {

    @PlanningId
    private String id;
    /** Whose visit it is; the rep comes from there. */
    private TerritoryPlace place;
    /** The days it may take: the store's allowed weekdays, on the weeks its frequency uses. */
    private List<Slot> allowedSlots;
    /** The day it has now, to keep stores on the day they know; null if none yet. */
    private Slot currentSlot;

    @PlanningVariable(valueRangeProviderRefs = "allowedSlots")
    private Slot slot;

    // For the solver's cloning
    TerritoryVisit() {
    }

    public TerritoryVisit(String id, TerritoryPlace place, List<Slot> allowedSlots, Slot currentSlot) {
        this.id = id;
        this.place = place;
        this.allowedSlots = List.copyOf(allowedSlots);
        this.currentSlot = currentSlot;
    }

    @ValueRangeProvider(id = "allowedSlots")
    public List<Slot> getAllowedSlots() {
        return allowedSlots;
    }

    /** The days of the cycle it takes place on, 0 to 27. */
    public List<Integer> cycleDays() {
        return slot == null ? List.of() : place.getFrequency().cycleDays(slot);
    }

    public boolean isMovedFromItsDay() {
        return currentSlot != null && slot != null && !currentSlot.equals(slot);
    }

    public String getId() {
        return id;
    }

    public TerritoryPlace getPlace() {
        return place;
    }

    public Slot getCurrentSlot() {
        return currentSlot;
    }

    public Slot getSlot() {
        return slot;
    }

    public void setSlot(Slot slot) {
        this.slot = slot;
    }

    @Override
    public String toString() {
        return id;
    }
}
