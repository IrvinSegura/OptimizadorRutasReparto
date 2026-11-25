package com.irvinsegura.routeplanner.tracking.web;

import com.irvinsegura.routeplanner.tracking.application.TrackingViews.LiveUpdate;
import com.irvinsegura.routeplanner.tracking.application.TrackingViews.VehiclePosition;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Server-sent events for the dispatchers watching a day: vehicle positions, route changes and fresh estimates of the
 * watcher's own organization. Positions of one route go out at most every few seconds however often phones send them;
 * the browser asks for the details it needs when an event arrives.
 */
@Component
class TrackingEventsHub {

    private static final long TIMEOUT_MILLIS = Duration.ofMinutes(30).toMillis();
    private static final Duration POSITION_INTERVAL = Duration.ofSeconds(5);

    private final Map<UUID, Set<Watcher>> watchers = new ConcurrentHashMap<>();
    private final Map<UUID, Instant> lastPositionSent = new ConcurrentHashMap<>();

    private record Watcher(SseEmitter emitter, LocalDate date) {
    }

    SseEmitter subscribe(UUID organizationId, LocalDate date) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MILLIS);
        Watcher watcher = new Watcher(emitter, date);
        watchers.computeIfAbsent(organizationId, id -> ConcurrentHashMap.newKeySet()).add(watcher);
        Runnable forget = () -> watchers.computeIfPresent(organizationId, (id, all) -> {
            all.remove(watcher);
            return all.isEmpty() ? null : all;
        });
        emitter.onCompletion(forget);
        emitter.onTimeout(forget);
        emitter.onError(error -> forget.run());
        send(emitter, SseEmitter.event().name("ready").data(date.toString()));
        return emitter;
    }

    @EventListener
    void on(LiveUpdate update) {
        Set<Watcher> all = watchers.get(update.organizationId());
        if (all == null || !due(update)) {
            return;
        }
        all.stream()
                .filter(watcher -> watcher.date().equals(update.serviceDate()))
                .forEach(watcher -> send(watcher.emitter(), SseEmitter.event().name(update.type())
                        .data(update.data())));
    }

    // Proxies close connections that stay silent; a comment keeps them open and finds the watchers that left
    @Scheduled(fixedDelay = 20_000)
    void heartbeat() {
        watchers.values().forEach(all -> all.forEach(watcher ->
                send(watcher.emitter(), SseEmitter.event().comment("keep-alive"))));
    }

    private boolean due(LiveUpdate update) {
        if (!(update.data() instanceof VehiclePosition position)) {
            return true;
        }
        Instant now = Instant.now();
        Instant previous = lastPositionSent.get(position.routeId());
        if (previous != null && previous.plus(POSITION_INTERVAL).isAfter(now)) {
            return false;
        }
        lastPositionSent.put(position.routeId(), now);
        return true;
    }

    // Requests, listeners and the heartbeat may send at once; an emitter takes one message at a time
    private static void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        synchronized (emitter) {
            try {
                emitter.send(event);
            } catch (IOException | IllegalStateException e) {
                // The watcher is gone: completing runs the cleanup
                emitter.complete();
            }
        }
    }
}
