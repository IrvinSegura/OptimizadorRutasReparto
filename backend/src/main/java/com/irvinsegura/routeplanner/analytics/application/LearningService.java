package com.irvinsegura.routeplanner.analytics.application;

import com.irvinsegura.routeplanner.analytics.domain.model.LearnedLocations;
import com.irvinsegura.routeplanner.analytics.domain.model.LearnedLocations.Proofs;
import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes;
import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes.Learned;
import com.irvinsegura.routeplanner.analytics.domain.model.ServiceTimes.Suggestion;
import com.irvinsegura.routeplanner.analytics.domain.port.LearningRepository;
import com.irvinsegura.routeplanner.customers.CustomerQueries;
import com.irvinsegura.routeplanner.customers.LocationDetails;
import com.irvinsegura.routeplanner.shared.domain.GeoPoint;
import com.irvinsegura.routeplanner.shared.domain.NotFoundException;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Suggestions learned from how the days went. They are only suggestions: the dispatcher applies one where the data
 * lives (a place's service time, in customers) or dismisses it. The organization must be bound.
 */
@Service
public class LearningService {

    private final LearningRepository learning;
    private final CustomerQueries customers;
    private final Clock clock;

    LearningService(LearningRepository learning, CustomerQueries customers, Clock clock) {
        this.learning = learning;
        this.customers = customers;
        this.clock = clock;
    }

    /**
     * Places whose recent visits take noticeably longer or shorter than the time plans use, the biggest difference
     * first. Dismissed ones stay hidden until the visits point somewhere else.
     */
    @Transactional(readOnly = true)
    public List<ServiceTimeSuggestion> serviceTimes() {
        Map<UUID, Integer> dismissed = learning.dismissedServiceTimes();
        return suggestions().stream()
                .filter(entry -> !ServiceTimes.dismissed(entry.suggestion(),
                        dismissed.get(entry.location().locationId())))
                .map(LearningService::view)
                .toList();
    }

    /**
     * Hides the place's current suggestion; a later one that differs noticeably shows again.
     */
    @Transactional
    public void dismissServiceTime(UUID locationId, UUID dismissedBy) {
        Placed placed = suggestions().stream()
                .filter(entry -> entry.location().locationId().equals(locationId))
                .findFirst()
                .orElseThrow(SuggestionNotFoundException::new);
        learning.dismissServiceTime(locationId, placed.suggestion().suggestedSeconds(), dismissedBy, clock.instant());
    }

    /**
     * Places whose recent proofs agree on a spot noticeably away from their point, the farthest first. Dismissed ones
     * stay hidden until the proofs point somewhere else.
     */
    @Transactional(readOnly = true)
    public List<LocationSuggestion> locations() {
        Map<UUID, GeoPoint> dismissed = learning.dismissedLocations();
        return locationSuggestions().stream()
                .filter(entry -> !LearnedLocations.dismissed(entry.suggestion(),
                        dismissed.get(entry.location().locationId())))
                .map(LearningService::view)
                .toList();
    }

    /**
     * Hides the place's current location suggestion; a later one somewhere else shows again.
     */
    @Transactional
    public void dismissLocation(UUID locationId, UUID dismissedBy) {
        Moved moved = locationSuggestions().stream()
                .filter(entry -> entry.location().locationId().equals(locationId))
                .findFirst()
                .orElseThrow(SuggestionNotFoundException::new);
        learning.dismissLocation(locationId, moved.suggestion().suggested(),
                (int) Math.round(moved.suggestion().distanceMeters()), dismissedBy, clock.instant());
    }

    private record Moved(LocationDetails location, LearnedLocations.Suggestion suggestion) {
    }

    private List<Moved> locationSuggestions() {
        List<Proofs> proofs = learning.proofPoints(LearnedLocations.RECENT_PROOFS, LearnedLocations.MIN_PROOFS);
        if (proofs.isEmpty()) {
            return List.of();
        }
        Map<UUID, LocationDetails> locations = customers.locations(proofs.stream().map(Proofs::locationId).toList());
        List<Moved> moved = new ArrayList<>();
        for (Proofs place : proofs) {
            LocationDetails location = locations.get(place.locationId());
            if (location != null) {
                LearnedLocations.suggest(place, location.point())
                        .ifPresent(suggestion -> moved.add(new Moved(location, suggestion)));
            }
        }
        moved.sort(Comparator.comparingDouble((Moved entry) -> entry.suggestion().distanceMeters()).reversed()
                .thenComparing(entry -> entry.location().customerName()));
        return moved;
    }

    private static LocationSuggestion view(Moved entry) {
        LocationDetails location = entry.location();
        LearnedLocations.Suggestion suggestion = entry.suggestion();
        return new LocationSuggestion(location.locationId(), location.customerId(), location.customerCode(),
                location.customerName(), location.label(), location.address(), suggestion.current().latitude(),
                suggestion.current().longitude(), suggestion.suggested().latitude(),
                suggestion.suggested().longitude(), (int) Math.round(suggestion.distanceMeters()),
                suggestion.proofs().points().size(), suggestion.agreeing(), suggestion.proofs().lastVisit());
    }

    private record Placed(LocationDetails location, Suggestion suggestion) {
    }

    private List<Placed> suggestions() {
        List<Learned> learned = learning.serviceTimes(ServiceTimes.RECENT_VISITS, ServiceTimes.MIN_VISITS,
                ServiceTimes.SHORTEST_SECONDS, ServiceTimes.LONGEST_SECONDS);
        if (learned.isEmpty()) {
            return List.of();
        }
        Map<UUID, LocationDetails> locations = customers.locations(learned.stream().map(Learned::locationId).toList());
        List<Placed> placed = new ArrayList<>();
        for (Learned place : learned) {
            LocationDetails location = locations.get(place.locationId());
            if (location != null) {
                ServiceTimes.suggest(place, location.serviceSeconds())
                        .ifPresent(suggestion -> placed.add(new Placed(location, suggestion)));
            }
        }
        placed.sort(Comparator.comparingInt((Placed entry) -> Math.abs(entry.suggestion().differenceSeconds()))
                .reversed()
                .thenComparing(entry -> entry.location().customerName()));
        return placed;
    }

    private static ServiceTimeSuggestion view(Placed entry) {
        LocationDetails location = entry.location();
        Suggestion suggestion = entry.suggestion();
        Learned learned = suggestion.learned();
        return new ServiceTimeSuggestion(location.locationId(), location.customerId(), location.customerCode(),
                location.customerName(), location.label(), suggestion.currentSeconds() / 60.0,
                suggestion.suggestedSeconds() / 60, learned.visits(), minutes(learned.lowSeconds()),
                minutes(learned.highSeconds()), learned.lastVisit());
    }

    // To a tenth of a minute
    private static double minutes(double seconds) {
        return Math.round(seconds / 6.0) / 10.0;
    }

    /**
     * @param currentMinutes what plans use now
     * @param suggestedMinutes the median of the recent visits, in whole minutes
     * @param lowMinutes a quarter of the visits take less than this; {@code highMinutes}, a quarter take more
     */
    public record ServiceTimeSuggestion(UUID locationId, UUID customerId, String customerCode, String customerName,
            String label, double currentMinutes, int suggestedMinutes, int visits, double lowMinutes,
            double highMinutes, LocalDate lastVisit) {
    }

    /**
     * @param distanceMeters how far the point would move
     * @param proofs the recent proofs it is learned from; {@code agreeing}, how many of them were recorded near the
     *     suggested point
     */
    public record LocationSuggestion(UUID locationId, UUID customerId, String customerCode, String customerName,
            String label, String address, double currentLatitude, double currentLongitude, double suggestedLatitude,
            double suggestedLongitude, int distanceMeters, int proofs, int agreeing, LocalDate lastVisit) {
    }

    static class SuggestionNotFoundException extends NotFoundException {

        SuggestionNotFoundException() {
            super("SUGGESTION_NOT_FOUND", "There is no suggestion for that place now");
        }
    }
}
