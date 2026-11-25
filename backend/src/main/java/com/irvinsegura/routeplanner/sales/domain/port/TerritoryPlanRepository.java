package com.irvinsegura.routeplanner.sales.domain.port;

import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan;
import com.irvinsegura.routeplanner.sales.domain.model.TerritoryPlan.Assignment;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TerritoryPlanRepository {

    void create(TerritoryPlan plan);

    Optional<TerritoryPlan> find(UUID id);

    List<TerritoryPlan> recent(int limit);

    boolean anySolving();

    List<Assignment> assignments(UUID planId);

    void solved(UUID id, long hardScore, long softScore, List<Assignment> assignments, Instant at);

    void failed(UUID id, String error, Instant at);

    void applied(UUID id, Instant at);
}
