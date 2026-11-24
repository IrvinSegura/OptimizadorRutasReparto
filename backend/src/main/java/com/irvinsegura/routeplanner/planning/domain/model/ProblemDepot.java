package com.irvinsegura.routeplanner.planning.domain.model;

import java.util.UUID;

public record ProblemDepot(UUID id, String name, double latitude, double longitude) {
}
