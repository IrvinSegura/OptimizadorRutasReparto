package com.irvinsegura.routeplanner.sales.domain.port;

import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.SalesVisit;
import com.irvinsegura.routeplanner.sales.domain.model.SalesRoute.VisitStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SalesRouteRepository {

    List<SalesRoute> day(LocalDate date);

    Optional<SalesRoute> route(LocalDate date, UUID repId);

    /** Whether any visit of the day already has an outcome. */
    boolean anyRecorded(LocalDate date);

    /** Replaces every route of the day with these. */
    void replaceDay(LocalDate date, List<SalesRoute> routes);

    /** The visit, with the rep and day of its route; locked until the transaction ends. */
    Optional<RepVisit> lockVisit(UUID visitId);

    void record(UUID visitId, VisitStatus status, String noOrderReason, UUID orderId, String orderRef,
            LocalDate deliveryDate, Instant at);

    /** Whether the action is new; it is kept as received either way. */
    boolean firstTime(UUID actionId, UUID repId, Instant at);

    /** The next order number of the delivery day, from 1; never handed out twice. */
    int nextOrderNumber(LocalDate deliveryDate);

    record RepVisit(SalesVisit visit, UUID repId, LocalDate visitDate) {
    }
}
