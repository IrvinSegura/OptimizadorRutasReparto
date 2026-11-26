package com.irvinsegura.routeplanner.orders.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderTest {

    private static final LocalDate DAY = LocalDate.parse("2026-11-17");
    private static final Instant NOW = Instant.parse("2026-11-16T16:00:00Z");

    @Test
    void referencesAndNotesAreTrimmedAndBlankMeansNone() {
        Order order = order("  P-100 ", OrderKind.DELIVERY, List.of(25_000L, 3L), List.of(0L, 0L), "   ");

        assertThat(order.externalRef()).isEqualTo("P-100");
        assertThat(order.notes()).isNull();
        assertThat(order("  ", OrderKind.DELIVERY, List.of(1L), List.of(0L), null).externalRef()).isNull();
    }

    @Test
    void referencesAreShortAndStartWithALetterOrDigit() {
        assertThatThrownBy(() -> order("-P1", OrderKind.DELIVERY, List.of(1L), List.of(0L), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> order("P".repeat(61), OrderKind.DELIVERY, List.of(1L), List.of(0L), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThat(order("ERP/2026#17.a_b-c", OrderKind.DELIVERY, List.of(1L), List.of(0L), null).externalRef())
                .isEqualTo("ERP/2026#17.a_b-c");
    }

    @Test
    void quantitiesAreOnePerDimensionAndNeverNegative() {
        assertThatThrownBy(() -> order(null, OrderKind.DELIVERY, List.of(), List.of(), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> order(null, OrderKind.DELIVERY, List.of(1L, 2L), List.of(0L), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> order(null, OrderKind.DELIVERY, List.of(-1L), List.of(0L), null))
                .isInstanceOf(InvalidOrderException.class);
    }

    @Test
    void theKindSaysWhatGoesAndWhatComesBack() {
        // A delivery collects nothing, a pickup delivers nothing and a delivery with return says what returns
        assertThatThrownBy(() -> order(null, OrderKind.DELIVERY, List.of(5L), List.of(1L), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> order(null, OrderKind.PICKUP, List.of(5L), List.of(1L), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> order(null, OrderKind.PICKUP, List.of(0L), List.of(0L), null))
                .isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> order(null, OrderKind.DELIVERY_AND_RETURN, List.of(5L), List.of(0L), null))
                .isInstanceOf(InvalidOrderException.class);

        assertThat(order(null, OrderKind.PICKUP, List.of(0L), List.of(4L), null).kind()).isEqualTo(OrderKind.PICKUP);
        assertThat(order(null, OrderKind.DELIVERY_AND_RETURN, List.of(5L), List.of(2L), null).pickup())
                .containsExactly(2L);
    }

    @Test
    void anAmountToCollectNeedsItsCurrencyAndAnUpperBound() {
        assertThatThrownBy(() -> withAmount(-1L, "MXN")).isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> withAmount(100_000_000_01L, "MXN")).isInstanceOf(InvalidOrderException.class);
        assertThatThrownBy(() -> withAmount(1_500_00L, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(withAmount(1_500_00L, "MXN").amountDueCents()).isEqualTo(1_500_00L);
    }

    @Test
    void missingQuantitiesAreZerosAndAWrongCountIsRefused() {
        assertThat(Order.quantities(null, 2)).containsExactly(0L, 0L);
        assertThat(Order.quantities(List.of(), 3)).containsExactly(0L, 0L, 0L);
        assertThatThrownBy(() -> Order.quantities(List.of(1L), 2)).isInstanceOf(InvalidOrderException.class);
    }

    @Test
    void anOrderFollowsItsLifeAndNeverGoesBackOnceDone() {
        Order pending = order(null, OrderKind.DELIVERY, List.of(1L), List.of(0L), null);
        Order planned = pending.movedTo(OrderStatus.PLANNED);
        Order inTransit = planned.movedTo(OrderStatus.IN_TRANSIT);
        Order delivered = inTransit.movedTo(OrderStatus.DELIVERED);

        assertThat(planned.movedTo(OrderStatus.PENDING).status()).isEqualTo(OrderStatus.PENDING);
        assertThatThrownBy(() -> pending.movedTo(OrderStatus.DELIVERED)).isInstanceOf(OrderStateException.class);
        assertThatThrownBy(() -> inTransit.movedTo(OrderStatus.CANCELLED)).isInstanceOf(OrderStateException.class);
        for (OrderStatus target : OrderStatus.values()) {
            assertThat(OrderStatus.DELIVERED.canMoveTo(target)).isFalse();
            assertThat(OrderStatus.CANCELLED.canMoveTo(target)).isFalse();
        }
        assertThatThrownBy(() -> delivered.movedTo(OrderStatus.PENDING)).isInstanceOf(OrderStateException.class);
    }

    @Test
    void onlyPendingOrdersAreEditedAndOnlyPendingOrFailedOnesRescheduled() {
        Order pending = order(null, OrderKind.DELIVERY, List.of(1L), List.of(0L), null);
        Order planned = pending.movedTo(OrderStatus.PLANNED);
        Order failed = planned.movedTo(OrderStatus.IN_TRANSIT).movedTo(OrderStatus.FAILED);

        assertThat(pending.edited(pending.customerId(), pending.locationId(), DAY, OrderKind.DELIVERY,
                OrderPriority.HIGH, List.of(2L), List.of(0L), null, Set.of(), null, "Tocar el timbre").notes())
                .isEqualTo("Tocar el timbre");
        assertThatThrownBy(() -> planned.edited(planned.customerId(), planned.locationId(), DAY, OrderKind.DELIVERY,
                OrderPriority.NORMAL, List.of(2L), List.of(0L), null, Set.of(), null, null))
                .isInstanceOf(OrderStateException.class);

        Order again = failed.rescheduledTo(DAY.plusDays(1));
        assertThat(again.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(again.serviceDate()).isEqualTo(DAY.plusDays(1));
        assertThatThrownBy(() -> planned.rescheduledTo(DAY.plusDays(1))).isInstanceOf(OrderStateException.class);
    }

    private static Order withAmount(Long cents, String currency) {
        return new Order(UUID.randomUUID(), null, UUID.randomUUID(), UUID.randomUUID(), DAY, OrderKind.DELIVERY,
                OrderPriority.NORMAL, List.of(1L), List.of(0L), null, Set.of(), cents, currency, null,
                OrderStatus.PENDING, 0, NOW);
    }

    private static Order order(String ref, OrderKind kind, List<Long> demand, List<Long> pickup, String notes) {
        return new Order(UUID.randomUUID(), ref, UUID.randomUUID(), UUID.randomUUID(), DAY, kind,
                OrderPriority.NORMAL, demand, pickup, null, Set.of(), null, null, notes, OrderStatus.PENDING, 0, NOW);
    }
}
