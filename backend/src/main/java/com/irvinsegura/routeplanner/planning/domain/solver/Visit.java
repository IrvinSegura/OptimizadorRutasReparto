package com.irvinsegura.routeplanner.planning.domain.solver;

import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.variable.InverseRelationShadowVariable;
import ai.timefold.solver.core.api.domain.variable.PreviousElementShadowVariable;
import ai.timefold.solver.core.api.domain.variable.ShadowSources;
import ai.timefold.solver.core.api.domain.variable.ShadowVariable;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.util.List;
import java.util.Set;

/**
 * One stop at a customer's door: the orders of one location delivered together. Times are seconds since local
 * midnight of the service date.
 */
@PlanningEntity
public class Visit {

    public enum Priority {
        NORMAL, HIGH, MUST_DELIVER
    }

    @PlanningId
    private String id;
    private int locationIndex;
    private long[] delivery;
    private long[] pickup;
    /** {@code windows[i] = {opens, closes}}, sorted; empty receives at any time. */
    private long[][] windows;
    private long serviceSeconds;
    private Priority priority;
    private Set<VehicleSkill> requiredSkills;
    /** How late after a window closes still counts as on time. */
    private long toleranceSeconds;
    /** The vehicle a person fixed it to; the optimizer may still change its place in that vehicle's route. */
    private String pinnedShiftId;
    /** The driver who usually serves the customer, set only when that driver works the day. */
    private String preferredDriverId;
    /** {@code {opens, closes}}: when the customer would rather receive, inside its windows; null if no preference. */
    private long[] preferredWindow;
    /** The restricted zones the location lies in. */
    private List<ZoneRule> zoneRules = List.of();

    @InverseRelationShadowVariable(sourceVariableName = "visits")
    private VehicleShift shift;

    @PreviousElementShadowVariable(sourceVariableName = "visits")
    private Visit previous;

    @ShadowVariable(supplierName = "arrivalTimeSupplier")
    private Long arrivalTime;

    @ShadowVariable(supplierName = "departureTimeSupplier")
    private Long departureTime;

    // For the solver's cloning
    Visit() {
    }

    public Visit(String id, int locationIndex, long[] delivery, long[] pickup, long[][] windows, long serviceSeconds,
            Priority priority, Set<VehicleSkill> requiredSkills, long toleranceSeconds) {
        this.id = id;
        this.locationIndex = locationIndex;
        this.delivery = delivery;
        this.pickup = pickup;
        this.windows = windows;
        this.serviceSeconds = serviceSeconds;
        this.priority = priority;
        this.requiredSkills = Set.copyOf(requiredSkills);
        this.toleranceSeconds = toleranceSeconds;
    }

    @ShadowSources({"previous.departureTime", "shift"})
    public Long arrivalTimeSupplier() {
        if (shift == null) {
            return null;
        }
        if (previous == null) {
            return shift.getStartTime()
                    + shift.travelSeconds(shift.getStartIndex(), locationIndex, shift.getStartTime());
        }
        Long previousDeparture = previous.getDepartureTime();
        return previousDeparture == null
                ? null
                : previousDeparture
                        + shift.travelSeconds(previous.getLocationIndex(), locationIndex, previousDeparture);
    }

    @ShadowSources("arrivalTime")
    public Long departureTimeSupplier() {
        return arrivalTime == null ? null : serviceStartFor(arrivalTime) + serviceSeconds;
    }

    /**
     * When service starts after arriving at {@code arrival}: at the first window still open, waiting if it has not
     * opened yet. After every window closed, service starts on arrival and the visit is late.
     */
    public long serviceStartFor(long arrival) {
        for (long[] window : windows) {
            if (arrival <= window[1]) {
                return Math.max(arrival, window[0]);
            }
        }
        return arrival;
    }

    public Long getServiceStart() {
        return arrivalTime == null ? null : serviceStartFor(arrivalTime);
    }

    /** Seconds after the last window closed, beyond the tolerance; 0 when on time or unassigned. */
    public long getLateSeconds() {
        if (arrivalTime == null || windows.length == 0) {
            return 0;
        }
        long lastClose = windows[windows.length - 1][1];
        return Math.max(0, arrivalTime - lastClose - toleranceSeconds);
    }

    /** Seconds waiting for a window to open; 0 when unassigned. */
    public long getWaitSeconds() {
        return arrivalTime == null ? 0 : serviceStartFor(arrivalTime) - arrivalTime;
    }

    public boolean isFirstOfRoute() {
        return shift != null && previous == null;
    }

    public boolean isMissingSkills() {
        return shift != null && !shift.getSkills().containsAll(requiredSkills);
    }

    /** On a vehicle that may not be in one of its zones when it arrives. */
    public boolean isInBlockedZone() {
        if (shift == null || arrivalTime == null || zoneRules.isEmpty()) {
            return false;
        }
        for (ZoneRule rule : zoneRules) {
            if (rule.blocks(shift.getVehicleType(), arrivalTime)) {
                return true;
            }
        }
        return false;
    }

    /** Served by someone other than the customer's usual driver, who works the day. */
    public boolean isAwayFromPreferredDriver() {
        return preferredDriverId != null && shift != null && !preferredDriverId.equals(shift.getDriverId());
    }

    /** Seconds the service starts before or after the preferred window; 0 inside it, without one, or unassigned. */
    public long getPreferredWindowDeviationSeconds() {
        Long start = getServiceStart();
        if (start == null || preferredWindow == null) {
            return 0;
        }
        return Math.max(0, preferredWindow[0] - start) + Math.max(0, start - preferredWindow[1]);
    }

    public long unassignedWeight() {
        return switch (priority) {
            case HIGH -> 10;
            case NORMAL, MUST_DELIVER -> 1;
        };
    }

    public String getId() {
        return id;
    }

    public int getLocationIndex() {
        return locationIndex;
    }

    public long[] getDelivery() {
        return delivery;
    }

    public long[] getPickup() {
        return pickup;
    }

    public long[][] getWindows() {
        return windows;
    }

    public long getServiceSeconds() {
        return serviceSeconds;
    }

    public Priority getPriority() {
        return priority;
    }

    public Set<VehicleSkill> getRequiredSkills() {
        return requiredSkills;
    }

    public String getPinnedShiftId() {
        return pinnedShiftId;
    }

    public void setPinnedShiftId(String pinnedShiftId) {
        this.pinnedShiftId = pinnedShiftId;
    }

    /**
     * Fixed to a vehicle and not on it.
     */
    public boolean isAwayFromItsPin() {
        return pinnedShiftId != null && (shift == null || !pinnedShiftId.equals(shift.getId()));
    }

    public String getPreferredDriverId() {
        return preferredDriverId;
    }

    public void setPreferredDriverId(String preferredDriverId) {
        this.preferredDriverId = preferredDriverId;
    }

    public long[] getPreferredWindow() {
        return preferredWindow;
    }

    public void setPreferredWindow(long[] preferredWindow) {
        this.preferredWindow = preferredWindow;
    }

    public List<ZoneRule> getZoneRules() {
        return zoneRules;
    }

    public void setZoneRules(List<ZoneRule> zoneRules) {
        this.zoneRules = List.copyOf(zoneRules);
    }

    public long getToleranceSeconds() {
        return toleranceSeconds;
    }

    public VehicleShift getShift() {
        return shift;
    }

    public void setShift(VehicleShift shift) {
        this.shift = shift;
    }

    public Visit getPrevious() {
        return previous;
    }

    public void setPrevious(Visit previous) {
        this.previous = previous;
    }

    public Long getArrivalTime() {
        return arrivalTime;
    }

    public void setArrivalTime(Long arrivalTime) {
        this.arrivalTime = arrivalTime;
    }

    public Long getDepartureTime() {
        return departureTime;
    }

    public void setDepartureTime(Long departureTime) {
        this.departureTime = departureTime;
    }

    @Override
    public String toString() {
        return id;
    }
}
