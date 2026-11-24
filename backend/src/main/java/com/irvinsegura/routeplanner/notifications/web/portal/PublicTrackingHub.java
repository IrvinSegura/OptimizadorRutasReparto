package com.irvinsegura.routeplanner.notifications.web.portal;

import com.irvinsegura.routeplanner.tracking.RouteActivity;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Live updates for customers on the tracking page. A route's activity (positions, estimates, dispatch changes) only
 * marks it changed; every few seconds each changed route tells its watchers once, and the page reads its stop again.
 * The event says nothing itself, so nothing about other stops of the route can leak through it.
 */
@Component
class PublicTrackingHub {

    // A customer leaves the page open: long enough to follow a delivery, short enough to forget abandoned tabs
    private static final long TIMEOUT_MILLIS = Duration.ofMinutes(20).toMillis();
    // Each watcher holds a connection open; past this many the page falls back to reading every so often
    static final int MAX_WATCHERS = 5_000;
    // One route's customers, a few tabs each; one link opened over and over cannot take the whole platform's share
    static final int MAX_WATCHERS_PER_ROUTE = 100;

    private final Map<UUID, Set<SseEmitter>> watchers = new ConcurrentHashMap<>();
    private final Set<UUID> changed = ConcurrentHashMap.newKeySet();
    private final AtomicInteger count = new AtomicInteger();

    SseEmitter subscribe(UUID routeId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MILLIS);
        if (count.incrementAndGet() > MAX_WATCHERS) {
            count.decrementAndGet();
            emitter.complete();
            return emitter;
        }
        boolean[] admitted = {false};
        watchers.compute(routeId, (id, all) -> {
            Set<SseEmitter> current = all == null ? ConcurrentHashMap.newKeySet() : all;
            if (current.size() < MAX_WATCHERS_PER_ROUTE) {
                admitted[0] = current.add(emitter);
            }
            return current.isEmpty() ? null : current;
        });
        if (!admitted[0]) {
            count.decrementAndGet();
            emitter.complete();
            return emitter;
        }
        Runnable forget = () -> watchers.computeIfPresent(routeId, (id, all) -> {
            if (all.remove(emitter)) {
                count.decrementAndGet();
            }
            return all.isEmpty() ? null : all;
        });
        emitter.onCompletion(forget);
        emitter.onTimeout(forget);
        emitter.onError(error -> forget.run());
        send(emitter, SseEmitter.event().name("ready").data("ok"));
        return emitter;
    }

    @EventListener
    void on(RouteActivity activity) {
        if (watchers.containsKey(activity.routeId())) {
            changed.add(activity.routeId());
        }
    }

    @Scheduled(fixedDelay = 3_000)
    void flush() {
        for (UUID routeId : Set.copyOf(changed)) {
            changed.remove(routeId);
            Set<SseEmitter> all = watchers.get(routeId);
            if (all != null) {
                all.forEach(emitter -> send(emitter, SseEmitter.event().name("changed").data(routeId.toString())));
            }
        }
    }

    // Proxies close connections that stay silent; a comment keeps them open and finds the watchers that left
    @Scheduled(fixedDelay = 20_000)
    void heartbeat() {
        watchers.values().forEach(all -> all.forEach(emitter ->
                send(emitter, SseEmitter.event().comment("keep-alive"))));
    }

    // The flush, the heartbeat and a new subscription may send at once; an emitter takes one message at a time
    private static void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        synchronized (emitter) {
            try {
                emitter.send(event);
            } catch (IOException | IllegalStateException e) {
                emitter.complete();
            }
        }
    }
}
