package com.irvinsegura.routeplanner.sales.domain.port;

import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Assignment;
import com.irvinsegura.routeplanner.sales.domain.model.VisitPlan;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VisitPlanRepository {

    List<VisitPlan> all();

    Optional<VisitPlan> find(UUID locationId);

    void save(VisitPlan plan, Instant at);

    /** Adds those whose location has no plan yet; returns how many were added. */
    int addMissing(Collection<VisitPlan> plans, Instant at);

    boolean delete(UUID locationId);

    /** Gives the stores their rep and days; plans not listed keep theirs. */
    void place(Collection<Assignment> assignments, Instant at);
}
