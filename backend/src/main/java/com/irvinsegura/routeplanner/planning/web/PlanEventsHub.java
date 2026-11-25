package com.irvinsegura.routeplanner.planning.web;

import com.irvinsegura.routeplanner.planning.application.PlanViews.PlanProgress;
import com.irvinsegura.routeplanner.planning.application.PlanViews.ScenarioSummary;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Server-sent events for whoever watches a scenario: its state when they connect, then every improvement while it is
 * optimized. Watchers are checked against the scenario when they subscribe, so events go by scenario id alone.
 */
@Component
class PlanEventsHub {

    private static final long TIMEOUT_MILLIS = Duration.ofMinutes(15).toMillis();

    private final Map<UUID, Set<SseEmitter>> watchers = new ConcurrentHashMap<>();

    SseEmitter subscribe(ScenarioSummary current) {
        UUID scenarioId = current.id();
        SseEmitter emitter = new SseEmitter(TIMEOUT_MILLIS);
        watchers.computeIfAbsent(scenarioId, id -> ConcurrentHashMap.newKeySet()).add(emitter);
        Runnable forget = () -> watchers.computeIfPresent(scenarioId, (id, emitters) -> {
            emitters.remove(emitter);
            return emitters.isEmpty() ? null : emitters;
        });
        emitter.onCompletion(forget);
        emitter.onTimeout(forget);
        emitter.onError(error -> forget.run());
        send(emitter, "status", current);
        return emitter;
    }

    @EventListener
    void on(PlanProgress progress) {
        Set<SseEmitter> emitters = watchers.get(progress.scenarioId());
        if (emitters != null) {
            emitters.forEach(emitter -> send(emitter, "progress", progress));
        }
    }

    // A new watcher's request and the solver's thread may send at once; an emitter takes one message at a time
    private static void send(SseEmitter emitter, String name, Object data) {
        synchronized (emitter) {
            try {
                emitter.send(SseEmitter.event().name(name).data(data));
            } catch (IOException | IllegalStateException e) {
                // The watcher is gone: completing runs the cleanup
                emitter.complete();
            }
        }
    }
}
