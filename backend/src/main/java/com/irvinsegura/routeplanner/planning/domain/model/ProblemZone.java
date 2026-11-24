package com.irvinsegura.routeplanner.planning.domain.model;

import java.time.LocalTime;
import java.util.Set;
import java.util.UUID;

/**
 * A restricted zone a stop lies in.
 *
 * @param from with {@code to}, the hours it holds; both null for the whole day
 */
public record ProblemZone(UUID id, String name, Set<String> blockedTypes, LocalTime from, LocalTime to) {

    public ProblemZone {
        blockedTypes = Set.copyOf(blockedTypes);
    }
}
