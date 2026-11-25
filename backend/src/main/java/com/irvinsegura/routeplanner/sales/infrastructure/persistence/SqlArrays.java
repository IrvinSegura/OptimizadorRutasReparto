package com.irvinsegura.routeplanner.sales.infrastructure.persistence;

import com.irvinsegura.routeplanner.sales.domain.model.VisitFrequency.Slot;
import java.sql.Array;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Weekdays and cycle days as the SMALLINT arrays the tables keep them in. */
final class SqlArrays {

    private SqlArrays() {
    }

    static Integer[] days(Collection<DayOfWeek> days) {
        return days.stream().sorted().map(DayOfWeek::getValue).toArray(Integer[]::new);
    }

    static Integer[] slots(Collection<Slot> slots) {
        return slots.stream().map(Slot::index).toArray(Integer[]::new);
    }

    static Set<DayOfWeek> days(Array array) throws SQLException {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (Object value : (Object[]) array.getArray()) {
            days.add(DayOfWeek.of(((Number) value).intValue()));
        }
        return days;
    }

    static List<Slot> slots(Array array) throws SQLException {
        List<Slot> slots = new ArrayList<>();
        for (Object value : (Object[]) array.getArray()) {
            slots.add(Slot.ofIndex(((Number) value).intValue()));
        }
        return slots;
    }
}
