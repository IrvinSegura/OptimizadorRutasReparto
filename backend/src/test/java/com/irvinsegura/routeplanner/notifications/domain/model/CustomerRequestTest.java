package com.irvinsegura.routeplanner.notifications.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.notifications.domain.model.CustomerRequest.Kind;
import com.irvinsegura.routeplanner.notifications.domain.model.NotificationErrors.InvalidCustomerRequestException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerRequestTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 12);

    private static CustomerRequest request(Kind kind, String message, LocalDate preferred) {
        return new CustomerRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), DAY, "Tienda El Sol", kind,
                message, preferred, Instant.parse("2026-11-12T15:00:00Z"));
    }

    @Test
    void notBeingThereNeedsNoMessage() {
        assertThat(request(Kind.NOT_AVAILABLE, "  ", null).message()).isNull();
    }

    @Test
    void instructionsAndProblemsSayWhat() {
        assertThatThrownBy(() -> request(Kind.INSTRUCTIONS, null, null))
                .isInstanceOf(InvalidCustomerRequestException.class);
        assertThatThrownBy(() -> request(Kind.PROBLEM, "", null)).isInstanceOf(InvalidCustomerRequestException.class);
        assertThat(request(Kind.INSTRUCTIONS, " Toca el timbre ", null).message()).isEqualTo("Toca el timbre");
    }

    @Test
    void anotherDayIsAfterThePlannedOneAndWithinAMonth() {
        assertThatThrownBy(() -> request(Kind.RESCHEDULE, null, null))
                .isInstanceOf(InvalidCustomerRequestException.class);
        assertThatThrownBy(() -> request(Kind.RESCHEDULE, null, DAY))
                .isInstanceOf(InvalidCustomerRequestException.class);
        assertThatThrownBy(() -> request(Kind.RESCHEDULE, null, DAY.plusDays(31)))
                .isInstanceOf(InvalidCustomerRequestException.class);
        assertThat(request(Kind.RESCHEDULE, null, DAY.plusDays(1)).preferredDate()).isEqualTo(DAY.plusDays(1));
    }

    @Test
    void onlyARescheduleKeepsADay() {
        assertThat(request(Kind.NOT_AVAILABLE, null, DAY.plusDays(2)).preferredDate()).isNull();
    }

    @Test
    void aLongMessageIsRejected() {
        assertThatThrownBy(() -> request(Kind.PROBLEM, "x".repeat(CustomerRequest.MAX_MESSAGE + 1), null))
                .isInstanceOf(InvalidCustomerRequestException.class);
    }

    @Test
    void onlyAProblemComesAfterTheDelivery() {
        assertThat(Kind.PROBLEM.afterDelivery()).isTrue();
        assertThat(Kind.RESCHEDULE.afterDelivery()).isFalse();
    }
}
