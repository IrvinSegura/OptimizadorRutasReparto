package com.irvinsegura.routeplanner.dispatch.domain.model;

import java.util.UUID;

public record StopOrder(UUID orderId, String orderRef, OrderOutcome outcome, String reason) {
}
