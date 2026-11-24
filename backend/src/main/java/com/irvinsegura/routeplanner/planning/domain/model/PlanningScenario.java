package com.irvinsegura.routeplanner.planning.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A day's planning attempt: the orders and vehicles as they were when it was created, and the best plan found.
 *
 * @param depotId only that depot's vehicles; null for all depots
 * @param solution null until optimized
 */
public record PlanningScenario(
        UUID id,
        LocalDate serviceDate,
        UUID depotId,
        String name,
        ScenarioStatus status,
        WeightProfile weightProfile,
        int timeLimitSeconds,
        ScenarioProblem problem,
        ScenarioSolution solution,
        Instant publishedAt,
        UUID publishedBy,
        int version,
        Instant createdAt) {

    public static final int MIN_TIME_LIMIT_SECONDS = 5;
    public static final int MAX_TIME_LIMIT_SECONDS = 600;

    public PlanningScenario {
        name = name == null || name.isBlank() ? "Plan " + serviceDate : name.strip();
        if (name.length() > 80) {
            throw new InvalidPlanException("The scenario name is too long (at most 80 characters)");
        }
        if (timeLimitSeconds < MIN_TIME_LIMIT_SECONDS || timeLimitSeconds > MAX_TIME_LIMIT_SECONDS) {
            throw new InvalidPlanException("The time limit must be between %d and %d seconds"
                    .formatted(MIN_TIME_LIMIT_SECONDS, MAX_TIME_LIMIT_SECONDS));
        }
    }

    public PlanningScenario withStatus(ScenarioStatus newStatus) {
        return new PlanningScenario(id, serviceDate, depotId, name, newStatus, weightProfile, timeLimitSeconds,
                problem, solution, publishedAt, publishedBy, version, createdAt);
    }

    public PlanningScenario withSolution(ScenarioSolution newSolution) {
        return new PlanningScenario(id, serviceDate, depotId, name, status, weightProfile, timeLimitSeconds,
                problem, newSolution, publishedAt, publishedBy, version, createdAt);
    }

    /**
     * The draft with a plan a person adjusted by hand.
     */
    public PlanningScenario adjusted(ScenarioSolution adjusted) {
        requireStatus(ScenarioStatus.DRAFT, "adjusted");
        if (solution == null) {
            throw new PlanStateException("Optimize the scenario before adjusting it");
        }
        return withSolution(adjusted);
    }

    public PlanningScenario published(UUID by, Instant at) {
        requireStatus(ScenarioStatus.DRAFT, "published");
        if (solution == null) {
            throw new PlanStateException("Optimize the scenario before publishing it");
        }
        if (solution.hardScore() < 0) {
            throw new PlanStateException("The plan breaks hard rules; see the explanation and fix them first");
        }
        return new PlanningScenario(id, serviceDate, depotId, name, ScenarioStatus.PUBLISHED, weightProfile,
                timeLimitSeconds, problem, solution, at, by, version, createdAt);
    }

    public PlanningScenario unpublished() {
        requireStatus(ScenarioStatus.PUBLISHED, "withdrawn");
        return new PlanningScenario(id, serviceDate, depotId, name, ScenarioStatus.DRAFT, weightProfile,
                timeLimitSeconds, problem, solution, null, null, version, createdAt);
    }

    /**
     * A newer plan took over its routes still in the depot; those already on the street stay with it.
     */
    public PlanningScenario replacedInPart() {
        requireStatus(ScenarioStatus.PUBLISHED, "replaced");
        return withStatus(ScenarioStatus.REPLACED);
    }

    public PlanningScenario startedSolving() {
        requireStatus(ScenarioStatus.DRAFT, "optimized");
        requireSolvable(problem, serviceDate);
        return withStatus(ScenarioStatus.SOLVING);
    }

    /**
     * The draft with a new snapshot of the day and the plan carried over onto it.
     */
    public PlanningScenario refreshed(ScenarioProblem newProblem, ScenarioSolution carried) {
        requireStatus(ScenarioStatus.DRAFT, "updated");
        requireSolvable(newProblem, serviceDate);
        return new PlanningScenario(id, serviceDate, depotId, name, status, weightProfile, timeLimitSeconds,
                newProblem, carried, publishedAt, publishedBy, version, createdAt);
    }

    /**
     * A new draft of the same day, settings and plan over a newer snapshot, to replace this published plan.
     */
    public PlanningScenario successor(UUID newId, ScenarioProblem newProblem, ScenarioSolution carried,
            Instant at) {
        requireStatus(ScenarioStatus.PUBLISHED, "updated as a new scenario");
        requireSolvable(newProblem, serviceDate);
        String suffix = " (actualizado)";
        String base = name.endsWith(suffix) ? name.substring(0, name.length() - suffix.length()) : name;
        String newName = base.length() + suffix.length() > 80
                ? base.substring(0, 80 - suffix.length()) + suffix
                : base + suffix;
        return new PlanningScenario(newId, serviceDate, depotId, newName, ScenarioStatus.DRAFT, weightProfile,
                timeLimitSeconds, newProblem, carried, null, null, 0, at);
    }

    private static void requireSolvable(ScenarioProblem problem, LocalDate serviceDate) {
        if (problem.visits().isEmpty()) {
            throw new InvalidPlanException("There are no orders to plan on " + serviceDate);
        }
        if (problem.shifts().isEmpty()) {
            throw new InvalidPlanException("No vehicle with a driver goes out on " + serviceDate);
        }
    }

    public PlanningScenario archived() {
        if (status == ScenarioStatus.SOLVING || status == ScenarioStatus.PUBLISHED) {
            throw new PlanStateException("Stop or withdraw the scenario before archiving it");
        }
        return withStatus(ScenarioStatus.ARCHIVED);
    }

    private void requireStatus(ScenarioStatus expected, String action) {
        if (status != expected) {
            throw new PlanStateException("Only a %s scenario can be %s; this one is %s"
                    .formatted(expected, action, status));
        }
    }
}
