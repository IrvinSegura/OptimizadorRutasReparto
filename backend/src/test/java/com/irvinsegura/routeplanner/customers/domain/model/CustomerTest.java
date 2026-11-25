package com.irvinsegura.routeplanner.customers.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.shared.domain.InvalidTimeWindowException;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CustomerTest {

    private static final Instant NOW = Instant.parse("2026-11-16T16:00:00Z");

    @Test
    void detailsAreTrimmedAndBlankOnesAreNone() {
        Customer customer = customer("  T-1 ", "  Abarrotes Lupita ", " ", " +52 81 1234 5678 ", "");

        assertThat(customer.code()).isEqualTo("T-1");
        assertThat(customer.name()).isEqualTo("Abarrotes Lupita");
        assertThat(customer.contactName()).isNull();
        assertThat(customer.phone()).isEqualTo("+52 81 1234 5678");
        assertThat(customer.email()).isNull();
        // Notices go in Spanish unless the customer reads English
        assertThat(customer.language()).isEqualTo("es");
    }

    @Test
    void theCodeIsHowImportsFindTheCustomerAgain() {
        assertThatThrownBy(() -> customer("", "Tienda", null, null, null)).isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> customer("#T1", "Tienda", null, null, null))
                .isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> customer("T".repeat(41), "Tienda", null, null, null))
                .isInstanceOf(InvalidCustomerException.class);
        assertThat(customer("ERP/00.17-a", "Tienda", null, null, null).code()).isEqualTo("ERP/00.17-a");
    }

    @Test
    void namesPhonesEmailsAndLanguagesMustBeUsable() {
        assertThatThrownBy(() -> customer("T1", " ", null, null, null)).isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> customer("T1", "x".repeat(Customer.MAX_NAME_LENGTH + 1), null, null, null))
                .isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> customer("T1", "Tienda", null, "12", null))
                .isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> customer("T1", "Tienda", null, null, "lupita@"))
                .isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> new Customer(UUID.randomUUID(), "T1", "Tienda", null, null, null, "fr", NOW))
                .isInstanceOf(InvalidCustomerException.class);
    }

    @Test
    void editingWithoutALanguageKeepsTheCurrentOne() {
        Customer english = new Customer(UUID.randomUUID(), "T1", "Corner Store", null, null, null, "en", NOW);

        assertThat(english.withDetails("Corner Store Inc", null, null, null, null).language()).isEqualTo("en");
        assertThat(english.withDetails("Corner Store Inc", null, null, null, "es").language()).isEqualTo("es");
        assertThat(english.withDetails("Corner Store Inc", null, null, null).code()).isEqualTo("T1");
    }

    @Test
    void daysAreReadAsPeopleWriteThem() {
        assertThat(WeeklyWindows.parseDays(null)).isEqualTo(WeeklyWindows.WORKING_DAYS);
        assertThat(WeeklyWindows.parseDays("L-V")).isEqualTo(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
        assertThat(WeeklyWindows.parseDays("l, x; v")).containsExactlyInAnyOrder(DayOfWeek.MONDAY,
                DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY);
        assertThat(WeeklyWindows.parseDays("1-3")).containsExactlyInAnyOrder(DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY);
        // A range may wrap past Sunday
        assertThat(WeeklyWindows.parseDays("S-L")).containsExactlyInAnyOrder(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY,
                DayOfWeek.MONDAY);
        assertThat(WeeklyWindows.parseDays("Todos")).hasSize(7);
        assertThatThrownBy(() -> WeeklyWindows.parseDays("Lunes")).isInstanceOf(InvalidCustomerException.class);
        assertThatThrownBy(() -> WeeklyWindows.parseDays("8")).isInstanceOf(InvalidCustomerException.class);
    }

    @Test
    void windowsOfADayAreSortedAndNeverOverlap() {
        TimeWindow afternoon = new TimeWindow(LocalTime.of(16, 0), LocalTime.of(18, 0));
        TimeWindow morning = new TimeWindow(LocalTime.of(8, 0), LocalTime.of(11, 0));
        WeeklyWindows windows = new WeeklyWindows(Map.of(DayOfWeek.MONDAY, List.of(afternoon, morning),
                DayOfWeek.SUNDAY, List.of()));

        assertThat(windows.on(DayOfWeek.MONDAY)).containsExactly(morning, afternoon);
        // A day without windows receives at any time, and is not kept
        assertThat(windows.days()).doesNotContainKey(DayOfWeek.SUNDAY);
        assertThat(windows.on(DayOfWeek.SUNDAY)).isEmpty();
        assertThatThrownBy(() -> new WeeklyWindows(Map.of(DayOfWeek.MONDAY,
                List.of(morning, new TimeWindow(LocalTime.of(10, 0), LocalTime.of(12, 0))))))
                .isInstanceOf(InvalidTimeWindowException.class);
        assertThat(WeeklyWindows.sameOn(WeeklyWindows.WORKING_DAYS, List.of(morning)).days()).hasSize(6);
    }

    private static Customer customer(String code, String name, String contact, String phone, String email) {
        return new Customer(UUID.randomUUID(), code, name, contact, phone, email, NOW);
    }
}
