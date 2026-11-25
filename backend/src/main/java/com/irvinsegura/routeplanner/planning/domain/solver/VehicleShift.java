package com.irvinsegura.routeplanner.planning.domain.solver;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.entity.PlanningPin;
import ai.timefold.solver.core.api.domain.variable.PlanningListVariable;
import com.irvinsegura.routeplanner.shared.domain.VehicleSkill;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * One vehicle with its driver on the service date, and the visits it makes in order. Times are seconds since local
 * midnight; money in cents.
 */
@PlanningEntity
public class VehicleShift {

    @PlanningId
    private String id;
    private int startIndex;
    private int endIndex;
    /** When it may leave the depot. */
    private long startTime;
    /** When it must be back at the depot. */
    private long endTime;
    private long maxWorkSeconds;
    private long[] capacity;
    private Set<VehicleSkill> skills;
    private long fixedCostCents;
    private long costPerKmCents;
    private long costPerHourCents;
    private TravelTimes travel;
    /** Who drives it; null when nobody is assigned. */
    private String driverId;
    /** The fleet's vehicle type, such as {@code TRUCK}: restricted zones keep some types out. */
    private String vehicleType;
    /** CO2 it gives off per kilometer; 0 when unknown. */
    private long co2GramsPerKm;
    /** Every visit of the plan, made or not, for {@link #spreadCostCents()}. */
    private int planVisits;
    /** A person fixed the whole route: the optimizer neither reorders it nor adds or takes stops. */
    @PlanningPin
    private boolean locked;

    @PlanningListVariable(allowsUnassignedValues = true)
    private List<Visit> visits = new ArrayList<>();

    // For the solver's cloning
    VehicleShift() {
    }

    public VehicleShift(String id, int startIndex, int endIndex, long startTime, long endTime, long maxWorkSeconds,
            long[] capacity, Set<VehicleSkill> skills, long fixedCostCents, long costPerKmCents,
            long costPerHourCents, TravelTimes travel) {
        this.id = id;
        this.startIndex = startIndex;
        this.endIndex = endIndex;
        this.startTime = startTime;
        this.endTime = endTime;
        this.maxWorkSeconds = maxWorkSeconds;
        this.capacity = capacity;
        this.skills = Set.copyOf(skills);
        this.fixedCostCents = fixedCostCents;
        this.costPerKmCents = costPerKmCents;
        this.costPerHourCents = costPerHourCents;
        this.travel = travel;
    }

    public long travelSeconds(int from, int to) {
        return travel.seconds(from, to);
    }

    /** Leaving at that time of day: traffic makes it longer at rush hour. */
    public long travelSeconds(int from, int to, long departure) {
        return travel.seconds(from, to, departure);
    }

    public boolean isUsed() {
        return !visits.isEmpty();
    }

    /**
     * The most the vehicle carries at any point, per dimension: it leaves with every delivery on board, drops each
     * visit's delivery and takes its pickup, so the peak may come halfway with returned crates.
     */
    public long[] peakLoad() {
        long[] load = new long[capacity.length];
        for (Visit visit : visits) {
            for (int d = 0; d < load.length; d++) {
                load[d] += visit.getDelivery()[d];
            }
        }
        long[] peak = load.clone();
        for (Visit visit : visits) {
            for (int d = 0; d < load.length; d++) {
                load[d] += visit.getPickup()[d] - visit.getDelivery()[d];
                peak[d] = Math.max(peak[d], load[d]);
            }
        }
        return peak;
    }

    /**
     * How far over capacity the peak load goes, in thousandths of each dimension's capacity summed over dimensions,
     * so a kilogram and a box over weigh alike relative to the vehicle.
     */
    public long capacityExcessPermille() {
        long[] peak = peakLoad();
        long excess = 0;
        for (int d = 0; d < capacity.length; d++) {
            if (peak[d] > capacity[d]) {
                excess += ceilDiv((peak[d] - capacity[d]) * 1000, capacity[d]);
            }
        }
        return excess;
    }

    /** When it leaves the depot: no earlier than needed to reach the first visit as it opens. */
    public long leaveTime() {
        if (visits.isEmpty()) {
            return startTime;
        }
        Visit first = visits.getFirst();
        Long serviceStart = first.getServiceStart();
        if (serviceStart == null) {
            return startTime;
        }
        return Math.max(startTime, serviceStart - travelSeconds(startIndex, first.getLocationIndex(), startTime));
    }

    /** When it is back at the depot; the start time for an unused vehicle. */
    public long returnTime() {
        if (visits.isEmpty()) {
            return startTime;
        }
        Visit last = visits.getLast();
        Long departure = last.getDepartureTime();
        return departure == null ? startTime
                : departure + travelSeconds(last.getLocationIndex(), endIndex, departure);
    }

    public long workSeconds() {
        return returnTime() - leaveTime();
    }

    public long overtimeSeconds() {
        return Math.max(0, returnTime() - endTime);
    }

    public long workdayExcessSeconds() {
        return Math.max(0, workSeconds() - maxWorkSeconds);
    }

    public long distanceMeters() {
        return sumLegs(true);
    }

    public long driveSeconds() {
        return sumLegs(false);
    }

    /** Distance at the vehicle's cost per km plus the driver's hours at the cost per hour, in cents. */
    public long distanceCostCents() {
        return distanceMeters() * costPerKmCents / 1000;
    }

    /** The CO2 of its distance; 0 for a vehicle whose emissions are unknown. */
    public long co2Grams() {
        return distanceMeters() * co2GramsPerKm / 1000;
    }

    public long timeCostCents() {
        return workSeconds() * costPerHourCents / 3600;
    }

    /**
     * This vehicle's part of the cost of spreading the plan's visits over several vehicles: a tenth of its fixed cost
     * times its share of the visits times the share left to the others. Summed over the vehicles it never reaches a
     * tenth of a fixed cost, so it hardly moves a plan; what it does is reward each stop taken out of a shorter route
     * into a longer one, which lets the search empty a route stop by stop. The fixed cost alone only pays off when the
     * last stop leaves, so local search seldom gets there.
     * <p>
     * It only takes trucks out when it outweighs the kilometers that emptying a route adds, so it trades distance for
     * vehicles: the fewer-vehicles profile turns it on (see {@code docs/optimization.md}).
     */
    public long spreadCostCents() {
        int made = visits.size();
        if (made == 0 || planVisits <= made || fixedCostCents == 0) {
            return 0;
        }
        long total = planVisits;
        return fixedCostCents * made * (total - made) / (SPREAD_SHARE * total * total);
    }

    // A tenth of the fixed cost at most
    private static final long SPREAD_SHARE = 10;

    private long sumLegs(boolean meters) {
        if (visits.isEmpty()) {
            return 0;
        }
        long total = 0;
        int from = startIndex;
        for (Visit visit : visits) {
            total += meters ? travel.meters(from, visit.getLocationIndex()) : travel.seconds(from,
                    visit.getLocationIndex());
            from = visit.getLocationIndex();
        }
        return total + (meters ? travel.meters(from, endIndex) : travel.seconds(from, endIndex));
    }

    static long ceilDiv(long dividend, long divisor) {
        return -Math.floorDiv(-dividend, divisor);
    }

    public String getId() {
        return id;
    }

    public int getStartIndex() {
        return startIndex;
    }

    public int getEndIndex() {
        return endIndex;
    }

    public long getStartTime() {
        return startTime;
    }

    public long getEndTime() {
        return endTime;
    }

    public long getMaxWorkSeconds() {
        return maxWorkSeconds;
    }

    public long[] getCapacity() {
        return capacity;
    }

    public Set<VehicleSkill> getSkills() {
        return skills;
    }

    public long getFixedCostCents() {
        return fixedCostCents;
    }

    public long getCostPerKmCents() {
        return costPerKmCents;
    }

    public long getCostPerHourCents() {
        return costPerHourCents;
    }

    public TravelTimes getTravel() {
        return travel;
    }

    public String getDriverId() {
        return driverId;
    }

    public void setDriverId(String driverId) {
        this.driverId = driverId;
    }

    public long getCo2GramsPerKm() {
        return co2GramsPerKm;
    }

    public void setCo2GramsPerKm(long co2GramsPerKm) {
        this.co2GramsPerKm = co2GramsPerKm;
    }

    public String getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(String vehicleType) {
        this.vehicleType = vehicleType;
    }

    /** Minutes from leaving the depot to returning, for balancing the drivers' days. */
    public long workMinutes() {
        return RoutingConstraintProvider.minutes(workSeconds());
    }

    void setPlanVisits(int planVisits) {
        this.planVisits = planVisits;
    }

    public boolean isLocked() {
        return locked;
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    public List<Visit> getVisits() {
        return visits;
    }

    public void setVisits(List<Visit> visits) {
        this.visits = visits;
    }

    @Override
    public String toString() {
        return id;
    }
}
