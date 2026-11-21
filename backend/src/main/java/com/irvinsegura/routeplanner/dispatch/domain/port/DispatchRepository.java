package com.irvinsegura.routeplanner.dispatch.domain.port;

import com.irvinsegura.routeplanner.dispatch.domain.model.Route;
import com.irvinsegura.routeplanner.dispatch.domain.model.RouteBreak;
import com.irvinsegura.routeplanner.dispatch.domain.model.Stop;
import com.irvinsegura.routeplanner.dispatch.domain.model.VehicleCheck;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's routes and their stops, breaks, truck checks and change receipts.
 */
public interface DispatchRepository {

    /**
     * @return false if the scenario already has a route for that vehicle: nothing was saved
     */
    boolean insertRoute(Route route, List<Stop> stops);

    /**
     * Saves the route if nobody changed it since it was read, and raises its version.
     *
     * @return false if someone else changed it first
     */
    boolean updateRoute(Route route);

    /**
     * Raises the route's version without other changes, e.g. when one of its stops changed.
     */
    void touchRoute(UUID routeId);

    Optional<Route> findRoute(UUID id);

    Optional<Route> findRouteForUpdate(UUID id);

    List<Route> routesOn(LocalDate date);

    /** The ids of every route of the days from one to another, both included. */
    List<UUID> routeIdsBetween(LocalDate from, LocalDate to);

    /**
     * Routes of the days from one to another (both included) nobody finished, oldest day first.
     */
    List<Route> unfinishedRoutesBetween(LocalDate from, LocalDate to);

    List<Route> routesOfDriver(UUID driverId, LocalDate date);

    /**
     * The driver's routes before a day, latest first.
     */
    List<Route> routesOfDriverBefore(UUID driverId, LocalDate before, int limit);

    /**
     * Stores the check of the truck before the route, unless the route has one.
     *
     * @return false if the route was checked before
     */
    boolean saveVehicleCheck(VehicleCheck check);

    Optional<VehicleCheck> vehicleCheckOf(UUID routeId);

    /**
     * Opens a break unless the route has one open already.
     *
     * @return false if one was open
     */
    boolean startBreak(RouteBreak routeBreak);

    /**
     * Closes the route's open break, at its start if {@code at} comes earlier.
     *
     * @return the closed break; empty if none was open
     */
    Optional<RouteBreak> endBreak(UUID routeId, Instant at);

    Map<UUID, List<RouteBreak>> breaksOf(Collection<UUID> routeIds);

    /**
     * The office changed the route at that time: the driver has something new to see.
     */
    void routeChanged(UUID routeId, Instant at);

    /**
     * The driver saw the route's changes; a change made after {@code at} is still unseen.
     */
    void routeChangesSeen(UUID routeId, Instant at);

    /**
     * The last change of each route the office changed, and whether the driver saw it.
     */
    Map<UUID, ChangeReceipt> changeReceiptsOf(Collection<UUID> routeIds);

    /**
     * @param seenAt null until the driver says they saw a change
     */
    record ChangeReceipt(Instant changedAt, Instant seenAt) {

        public boolean seen() {
            return seenAt != null && !seenAt.isBefore(changedAt);
        }
    }

    List<Route> routesOfScenario(UUID scenarioId);

    /**
     * The scenario's routes, locked in id order so a driver cannot start one while its plan is withdrawn.
     */
    List<Route> routesOfScenarioForUpdate(UUID scenarioId);

    /**
     * Deletes the scenario's routes no driver started, with their stops.
     */
    int deleteUnstartedRoutesOf(UUID scenarioId);

    /**
     * Deletes the scenario's routes no driver started that were created before a time: what is left of an earlier
     * publication whose withdrawal was not processed yet.
     */
    int deleteUnstartedRoutesCreatedBefore(UUID scenarioId, Instant before);

    /**
     * Puts a new stop on its route at its sequence; the stops from that sequence on move one place back, and their
     * versions move so phones download them again.
     */
    void insertStop(Stop stop);

    /**
     * New places on their route for some of its stops; their versions move so phones download them again.
     *
     * @param sequences the new sequence by stop id
     */
    void resequenceStops(UUID routeId, Map<UUID, Integer> sequences);

    /**
     * New planned times for a stop.
     */
    void replanStop(UUID stopId, Instant plannedArrival, Instant plannedDeparture);

    /**
     * @return false if someone else changed the stop first
     */
    boolean updateStop(Stop stop);

    /**
     * Adds a line to the notes of a stop still to be visited.
     *
     * @return false when the stop is closed or missing
     */
    boolean appendStopNote(UUID stopId, String note);

    Optional<Stop> findStop(UUID id);

    Optional<Stop> findStopForUpdate(UUID id);

    List<Stop> stopsOf(UUID routeId);

    Map<UUID, List<Stop>> stopsOf(Collection<UUID> routeIds);

    /**
     * The stop that carries an order, on its latest route; cancelled stops left out.
     */
    Optional<Stop> stopOfOrder(UUID orderId);

    /**
     * The stops at a customer's place on routes between two days, latest planned arrival first, cancelled ones left
     * out.
     */
    List<Stop> stopsAtLocation(UUID locationId, LocalDate from, LocalDate to, int limit);

    int lastSequenceOf(UUID routeId);
}
