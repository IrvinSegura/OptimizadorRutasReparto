package com.irvinsegura.routeplanner.fleet.domain.port;

import com.irvinsegura.routeplanner.fleet.domain.model.ArchivedItem;
import com.irvinsegura.routeplanner.fleet.domain.model.Assignment;
import com.irvinsegura.routeplanner.fleet.domain.model.Catalog;
import com.irvinsegura.routeplanner.fleet.domain.model.Depot;
import com.irvinsegura.routeplanner.fleet.domain.model.Driver;
import com.irvinsegura.routeplanner.fleet.domain.model.Vehicle;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The bound organization's fleet. Archived items are hidden from every finder.
 */
public interface FleetRepository {

    void insertDepot(Depot depot);

    void updateDepot(Depot depot);

    Optional<Depot> findDepot(UUID id);

    List<Depot> depots();

    void archiveDepot(UUID id, Instant at);

    void insertVehicle(Vehicle vehicle);

    void updateVehicle(Vehicle vehicle);

    Optional<Vehicle> findVehicle(UUID id);

    Optional<Vehicle> findVehicleByPlate(String plate);

    List<Vehicle> vehicles();

    void archiveVehicle(UUID id, Instant at);

    void insertDriver(Driver driver);

    void updateDriver(Driver driver);

    Optional<Driver> findDriver(UUID id);

    List<Driver> drivers();

    void archiveDriver(UUID id, Instant at);

    /** Depots, vehicles and drivers archived, the latest first. */
    List<ArchivedItem> archived(int limit);

    Optional<ArchivedItem> findArchived(Catalog catalog, UUID id);

    /** Brings it back as it was when archived. */
    void restore(Catalog catalog, UUID id);

    /** The availability saved for a day; empty if nobody saved one. */
    Optional<List<Assignment>> availability(LocalDate date);

    void replaceAvailability(LocalDate date, List<Assignment> assignments);
}
