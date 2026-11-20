package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.Backtest;
import com.irvinsegura.routeplanner.analytics.domain.model.TrafficLearning.LegObservation;
import com.irvinsegura.routeplanner.analytics.domain.port.LegObservationRepository;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.RouteOutcome;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.StopOutcome;
import com.irvinsegura.routeplanner.dispatch.DispatchQueries.TrackedRoute;
import com.irvinsegura.routeplanner.geo.TrafficProfile;
import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import com.irvinsegura.routeplanner.geo.TrafficProfiles;
import com.irvinsegura.routeplanner.geo.TrafficProfiles.TrafficState;
import com.irvinsegura.routeplanner.geo.TravelMatrix;
import com.irvinsegura.routeplanner.geo.TravelMatrixProvider;
import com.irvinsegura.routeplanner.organizations.Organizations;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.UnavailableException;
import com.irvinsegura.routeplanner.shared.tenancy.TenantContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Learns how much longer than the routing engine says the organization's trucks take, by kind of day and band of the
 * hour, and shows what that would have changed on the last weeks. Like every suggestion it changes nothing on its own:
 * an administrator turns the factors on. The organization must be bound. The routing engine is asked outside any
 * transaction.
 */
@Service
public class TrafficLearningService {

    private static final Logger log = LoggerFactory.getLogger(TrafficLearningService.class);

    private final LegObservationRepository legs;
    private final DispatchQueries dispatch;
    private final TravelMatrixProvider travel;
    private final TrafficProfiles traffic;
    private final Organizations organizations;
    private final TransactionTemplate transactions;
    private final TransactionTemplate reads;
    private final Clock clock;

    TrafficLearningService(LegObservationRepository legs, DispatchQueries dispatch, TravelMatrixProvider travel,
            TrafficProfiles traffic, Organizations organizations, PlatformTransactionManager transactionManager,
            Clock clock) {
        this.legs = legs;
        this.dispatch = dispatch;
        this.travel = travel;
        this.traffic = traffic;
        this.organizations = organizations;
        this.transactions = new TransactionTemplate(transactionManager);
        this.reads = new TransactionTemplate(transactionManager);
        this.reads.setReadOnly(true);
        this.clock = clock;
    }

    /**
     * Keeps the legs a finished route drove: from the depot to the first stop it reached, then stop to stop, each from
     * the previous proof to the arrival. A route not finished (or gone) keeps none. Doing it twice keeps the same.
     *
     * @return how many legs were kept
     */
    public int observeRoute(UUID routeId) {
        Optional<Driven> driven = reads.execute(status -> dispatch.outcome(routeId)
                .filter(route -> "COMPLETED".equals(route.status()) && route.startedAt() != null)
                .flatMap(route -> dispatch.route(routeId).map(tracked -> new Driven(route, tracked))));
        if (driven.isEmpty()) {
            transactions.executeWithoutResult(status -> legs.replaceRoute(routeId, List.of()));
            return 0;
        }
        RouteOutcome route = driven.get().outcome();
        List<StopOutcome> reached = route.stops().stream()
                .filter(stop -> stop.arrivedAt() != null)
                .sorted(Comparator.comparing(StopOutcome::arrivedAt))
                .toList();
        if (reached.isEmpty()) {
            return 0;
        }
        List<GeoPoint> points = new ArrayList<>();
        points.add(driven.get().tracked().depot());
        reached.forEach(stop -> points.add(stop.point()));
        TravelMatrix matrix;
        try {
            matrix = travel.matrix(points);
        } catch (UnavailableException e) {
            log.warn("Routing engine unavailable, the legs of route {} wait for the nightly run: {}", routeId,
                    e.getMessage());
            return 0;
        }
        List<LegObservation> observed = new ArrayList<>();
        for (int i = 0; i < reached.size(); i++) {
            StopOutcome stop = reached.get(i);
            Instant departed = i == 0 ? route.startedAt() : reached.get(i - 1).completedAt();
            if (departed == null || !stop.arrivedAt().isAfter(departed)) {
                continue;
            }
            long actual = Duration.between(departed, stop.arrivedAt()).toSeconds();
            observed.add(new LegObservation(stop.id(), route.id(), route.serviceDate(), departed, stop.arrivedAt(),
                    Math.toIntExact(matrix.seconds(i, i + 1)), Math.toIntExact(Math.min(actual, Integer.MAX_VALUE)),
                    stop.serviceSeconds()));
        }
        transactions.executeWithoutResult(status -> legs.replaceRoute(routeId, observed));
        return observed.size();
    }

    /** {@link #observeRoute} for every route of the days, for the nightly run. */
    public int observeDays(LocalDate from, LocalDate to) {
        List<UUID> routes = reads.execute(status -> dispatch.routeIdsBetween(from, to));
        int kept = 0;
        for (UUID routeId : routes) {
            try {
                kept += observeRoute(routeId);
            } catch (RuntimeException e) {
                log.warn("Could not keep the legs of route {}", routeId, e);
            }
        }
        return kept;
    }

    /**
     * Learns the factors again from the last {@value TrafficLearning#LEARN_DAYS} days. Whether they apply does not
     * change.
     */
    public TrafficSuggestion learn() {
        ZoneId zone = zone();
        LocalDate today = LocalDate.now(clock.withZone(zone));
        List<LegObservation> recent = reads.execute(status ->
                legs.between(today.minusDays(TrafficLearning.LEARN_DAYS - 1L), today));
        List<Factor> factors = TrafficLearning.learn(recent, zone);
        traffic.replaceLearned(factors, clock.instant());
        return view(recent, today, zone);
    }

    /** What was learned, whether it applies, and what it would have changed on the last weeks. */
    public TrafficSuggestion suggestion() {
        ZoneId zone = zone();
        LocalDate today = LocalDate.now(clock.withZone(zone));
        List<LegObservation> recent = reads.execute(status ->
                legs.between(today.minusDays(TrafficLearning.LEARN_DAYS - 1L), today));
        return view(recent, today, zone);
    }

    public TrafficSuggestion setEnabled(boolean enabled, UUID changedBy) {
        traffic.setEnabled(enabled, changedBy, clock.instant());
        return suggestion();
    }

    private TrafficSuggestion view(List<LegObservation> recent, LocalDate today, ZoneId zone) {
        TrafficState state = traffic.state();
        List<Band> bands = state.factors().stream()
                .map(factor -> new Band(factor.dayKind().name(), factor.bandStartHour(),
                        TrafficProfile.bandEnd(factor.bandStartHour()), factor.factor(), factor.samples()))
                .toList();
        BacktestView backtest = TrafficLearning.backtest(recent, today.minusDays(TrafficLearning.LEARN_DAYS - 1L),
                today, zone).map(TrafficLearningService::view).orElse(null);
        return new TrafficSuggestion(state.enabled(), state.learnedAt(), state.changedAt(), recent.size(),
                TrafficLearning.MIN_SAMPLES, bands, backtest);
    }

    private static BacktestView view(Backtest test) {
        Double improvement = test.etaErrorBefore() == 0 ? null : 1 - test.etaErrorAfter() / test.etaErrorBefore();
        return new BacktestView(test.trainedFrom(), test.trainedTo(), test.testedFrom(), test.testedTo(),
                test.routes(), test.legs(), minutes(test.legErrorBefore()), minutes(test.legErrorAfter()),
                test.stops(), minutes(test.etaErrorBefore()), minutes(test.etaErrorAfter()), improvement);
    }

    private ZoneId zone() {
        UUID organizationId = TenantContext.requireOrganizationId();
        return reads.execute(status -> organizations.operatingSettings(organizationId).timeZone());
    }

    // To a tenth of a minute
    private static double minutes(double seconds) {
        return Math.round(seconds / 6.0) / 10.0;
    }

    private record Driven(RouteOutcome outcome, TrackedRoute tracked) {
    }

    /**
     * @param legs legs kept in the last {@value TrafficLearning#LEARN_DAYS} days
     * @param minSamples legs a band needs to have its own factor
     * @param factors one per kind of day and band with data; empty until learned
     * @param backtest null until there are legs both before and within the last {@value TrafficLearning#TEST_DAYS}
     *     days
     */
    public record TrafficSuggestion(boolean enabled, Instant learnedAt, Instant changedAt, int legs, int minSamples,
            List<Band> factors, BacktestView backtest) {
    }

    /**
     * @param dayKind WEEKDAY, SATURDAY or SUNDAY
     * @param toHour exclusive
     * @param samples 0 when the band had too few legs and borrows its whole day's factor
     */
    public record Band(String dayKind, int fromHour, int toHour, double factor, int samples) {
    }

    /**
     * Factors learned up to {@code trainedTo}, tried on the days after it. Errors are average minutes, either way.
     *
     * @param etaErrorBeforeMinutes each stop's arrival against the estimate replayed from its route's start
     * @param improvement how much smaller the arrival error gets with the factors: 0.2 is 20 %
     */
    public record BacktestView(LocalDate trainedFrom, LocalDate trainedTo, LocalDate testedFrom, LocalDate testedTo,
            int routes, int legs, double legErrorBeforeMinutes, double legErrorAfterMinutes, int stops,
            double etaErrorBeforeMinutes, double etaErrorAfterMinutes, Double improvement) {
    }
}
