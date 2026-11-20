package com.irvinsegura.routeplanner.analytics.domain.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Which places will probably order on a day, and how much, read from what they ordered in the last weeks. Two plain
 * methods a dispatcher can check by hand:
 * <ul>
 * <li><b>Weekday habit</b>: a place that ordered on at least half of the last eight Mondays orders next Monday too,
 * the average of those Mondays. One that orders every other Monday (fortnightly) is only expected on its weeks. A
 * place with habits is only expected on its habit days, and only if those days explain most of its orders: a place
 * that orders at random gathers four Mondays out of eight by chance.</li>
 * <li><b>Croston</b>, for places without a weekday habit that order every so many days: the interval between orders
 * and their size, each smoothed so one odd order barely moves them. The place is expected on the first day anyone
 * orders once the interval has passed since its last order, with that size; if it skipped that one, once more after
 * a second interval, with less confidence. Expecting it every day until it orders would mostly be wrong.</li>
 * </ul>
 * Nothing is ordered until a person applies the suggestion. {@link #backtest} measures how well it would have done.
 */
public final class DemandForecast {

    /** How far back a place's orders are read: twelve weeks. */
    public static final int HISTORY_DAYS = 84;
    /** A weekday habit is read over the last eight of that weekday. */
    public static final int WEEKDAY_WEEKS = 8;

    // Fewer weeks than this since the place's first order say too little about a weekday
    static final int MIN_WEEKS = 4;
    // Ordering on at least half of those weekdays is a habit; on three quarters, a firm one
    static final double HABIT_SHARE = 0.5;
    static final double FIRM_SHARE = 0.75;
    // The habits must account for this share of the place's orders in those weeks
    static final double HABIT_COVERAGE = 0.6;
    // Three orders give two intervals, the least to say how often a place orders
    static final int MIN_ORDERS = 3;
    // Croston's smoothing: low, since a store's habits change slowly
    static final double ALPHA = 0.2;

    private DemandForecast() {
    }

    public enum Method {
        /** The place's habit on this weekday. */
        WEEKDAY,
        /** Croston's method, for places that order every so many days. */
        INTERMITTENT
    }

    public enum Confidence {
        HIGH, MEDIUM, LOW
    }

    /**
     * What a place ordered on one day, all its orders added up.
     *
     * @param quantities per capacity dimension of the organization, in base units
     */
    public record DayDemand(LocalDate date, long[] quantities) {
    }

    /**
     * A place's orders, one entry per day, oldest first.
     */
    public record History(UUID locationId, UUID customerId, List<DayDemand> days) {

        public History {
            days = List.copyOf(days);
        }
    }

    /**
     * @param quantities what the place will probably ask for, per capacity dimension, in base units
     * @param cadenceWeeks for {@link Method#WEEKDAY}, 1 when the place orders on this weekday every week and 2 when
     *        every other week; 0 otherwise
     * @param weeksSeen for {@link Method#WEEKDAY}, of the last eight of this weekday (for a fortnightly habit, of
     *        the four or fewer of its own weeks), how many the place was already ordering by; {@code weeksOrdered}, on
     *        how many of them it ordered
     * @param intervalDays for {@link Method#INTERMITTENT}, the smoothed days between its orders; 0 otherwise
     * @param daysSinceLast days from its last order to the forecast day
     */
    public record Forecast(UUID locationId, UUID customerId, LocalDate date, Method method, Confidence confidence,
            List<Long> quantities, int cadenceWeeks, int weeksSeen, int weeksOrdered, double intervalDays,
            LocalDate lastOrder, int daysSinceLast) {

        public Forecast {
            quantities = List.copyOf(quantities);
        }
    }

    /**
     * How the forecasts of past days compare with what was ordered on them, each made only from the orders before it.
     *
     * @param suggested place-days the forecast expected; {@code ordered}, place-days that ordered; {@code hits}, both
     * @param precision of the expected place-days, the share that ordered; null if none was expected
     * @param recall of the place-days that ordered, the share that was expected; null if none ordered
     * @param wape the quantity missed or overshot over the quantity ordered, on {@code dimension}; null if nothing was
     *        ordered. {@code naiveWape} is the same for repeating what each place ordered a week before
     */
    public record Accuracy(LocalDate from, LocalDate to, int dimension, int suggested, int ordered, int hits,
            Double precision, Double recall, Double wape, Double naiveWape) {
    }

    /**
     * Every place expected to order on the day, from their orders before it. A weekday on which nobody ordered in the
     * whole window (Sundays, say) expects nobody.
     */
    public static List<Forecast> forecastAll(Collection<History> histories, LocalDate date) {
        Set<DayOfWeek> orderingDays = orderingDays(histories, date);
        if (!orderingDays.contains(date.getDayOfWeek())) {
            return List.of();
        }
        List<Forecast> forecasts = new ArrayList<>();
        for (History history : histories) {
            forecast(history, date, orderingDays).ifPresent(forecasts::add);
        }
        return forecasts;
    }

    /**
     * What the place will probably order on the day, from its orders in the {@value #HISTORY_DAYS} days before, when
     * orders come in every day of the week.
     */
    public static Optional<Forecast> forecast(History history, LocalDate date) {
        return forecast(history, date, EnumSet.allOf(DayOfWeek.class));
    }

    /**
     * @param orderingDays the weekdays anyone orders on: a place due on another day is expected on the next of these
     */
    static Optional<Forecast> forecast(History history, LocalDate date, Set<DayOfWeek> orderingDays) {
        List<DayDemand> past = window(history.days(), date);
        if (past.isEmpty()) {
            return Optional.empty();
        }
        Map<LocalDate, DayDemand> byDate = new HashMap<>();
        past.forEach(day -> byDate.put(day.date(), day));
        LocalDate first = past.getFirst().date();
        boolean anyHabit = false;
        int habitOrders = 0;
        WeekdayReading today = null;
        for (DayOfWeek day : DayOfWeek.values()) {
            WeekdayReading reading = readWeekday(byDate, first, date, day);
            if (reading.habit()) {
                anyHabit = true;
                habitOrders += reading.ordered();
            }
            if (day == date.getDayOfWeek()) {
                today = reading;
            }
        }
        DayDemand last = past.getLast();
        int sinceLast = (int) ChronoUnit.DAYS.between(last.date(), date);
        // Habits must explain most of what the place orders: a place ordering at random now and then piles up four
        // Mondays out of eight by chance
        if (anyHabit && habitOrders >= HABIT_COVERAGE * recentOrders(past, date)) {
            // A place with habits orders on its days: Croston would also expect it on the others
            if (!today.habit() || !today.due()) {
                return Optional.empty();
            }
            Confidence confidence = today.ordered() >= FIRM_SHARE * today.seen() ? Confidence.HIGH : Confidence.MEDIUM;
            return Optional.of(new Forecast(history.locationId(), history.customerId(), date, Method.WEEKDAY,
                    confidence, today.average(), today.cadenceWeeks(), today.seen(), today.ordered(), 0, last.date(),
                    sinceLast));
        }
        return intermittent(history, past, date, sinceLast, orderingDays);
    }

    /**
     * Forecasts each day from {@code from} to {@code to} with only the orders before it, and compares with what was
     * ordered.
     *
     * @param dimension which capacity dimension quantities are compared on: the organization's first, usually
     */
    public static Accuracy backtest(Collection<History> histories, LocalDate from, LocalDate to, int dimension) {
        Map<UUID, Map<LocalDate, DayDemand>> actual = new HashMap<>();
        for (History history : histories) {
            Map<LocalDate, DayDemand> days = new HashMap<>();
            history.days().forEach(day -> days.put(day.date(), day));
            actual.put(history.locationId(), days);
        }
        int suggested = 0;
        int ordered = 0;
        int hits = 0;
        long error = 0;
        long naiveError = 0;
        long total = 0;
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            Map<UUID, Forecast> expected = new HashMap<>();
            for (Forecast forecast : forecastAll(histories, date)) {
                expected.put(forecast.locationId(), forecast);
            }
            for (History history : histories) {
                Map<LocalDate, DayDemand> days = actual.get(history.locationId());
                DayDemand day = days.get(date);
                Forecast forecast = expected.get(history.locationId());
                long real = day == null ? 0 : quantity(day.quantities(), dimension);
                long guess = forecast == null ? 0 : forecast.quantities().get(dimension);
                DayDemand weekBefore = days.get(date.minusWeeks(1));
                long naive = weekBefore == null ? 0 : quantity(weekBefore.quantities(), dimension);
                suggested += forecast == null ? 0 : 1;
                ordered += day == null ? 0 : 1;
                hits += forecast != null && day != null ? 1 : 0;
                error += Math.abs(guess - real);
                naiveError += Math.abs(naive - real);
                total += real;
            }
        }
        return new Accuracy(from, to, dimension, suggested, ordered, hits,
                suggested == 0 ? null : (double) hits / suggested, ordered == 0 ? null : (double) hits / ordered,
                total == 0 ? null : (double) error / total, total == 0 ? null : (double) naiveError / total);
    }

    /**
     * Adds up a place's orders by day, oldest first.
     *
     * @param orders each order's day and quantities, in any order
     */
    public static List<DayDemand> byDay(List<Map.Entry<LocalDate, List<Long>>> orders, int dimensions) {
        Map<LocalDate, long[]> sums = new java.util.TreeMap<>();
        for (Map.Entry<LocalDate, List<Long>> order : orders) {
            long[] sum = sums.computeIfAbsent(order.getKey(), date -> new long[dimensions]);
            for (int d = 0; d < dimensions && d < order.getValue().size(); d++) {
                sum[d] += order.getValue().get(d);
            }
        }
        List<DayDemand> days = new ArrayList<>();
        sums.forEach((date, quantities) -> days.add(new DayDemand(date, quantities)));
        return days;
    }

    /**
     * What the last eight of one weekday show.
     *
     * @param cadenceWeeks 1 for a weekly habit, 2 for every other week, 0 for no habit
     * @param due whether the habit falls on the forecast week: a fortnightly place skips every other one
     * @param seen the weeks the habit is read over (for a fortnightly one, those of its own weeks), {@code ordered}
     *        the ones it ordered on
     */
    private record WeekdayReading(int cadenceWeeks, boolean due, int seen, int ordered, List<Long> average) {

        boolean habit() {
            return cadenceWeeks > 0;
        }

        static WeekdayReading none(int seen, int ordered) {
            return new WeekdayReading(0, false, seen, ordered, List.of());
        }
    }

    // The last eight of that weekday before the date, counting only those since the place's first order. Week 0 is
    // the latest; the forecast day is week -1, so a fortnightly habit on odd weeks falls on it
    private static WeekdayReading readWeekday(Map<LocalDate, DayDemand> byDate, LocalDate first, LocalDate date,
            DayOfWeek day) {
        LocalDate latest = date.minusDays(1).with(TemporalAdjusters.previousOrSame(day));
        int seen = 0;
        int[] weeksOf = new int[2];
        List<List<long[]>> hitsOf = List.of(new ArrayList<>(), new ArrayList<>());
        for (int week = 0; week < WEEKDAY_WEEKS; week++) {
            LocalDate candidate = latest.minusWeeks(week);
            if (candidate.isBefore(first)) {
                break;
            }
            seen++;
            weeksOf[week % 2]++;
            DayDemand ordered = byDate.get(candidate);
            if (ordered != null) {
                hitsOf.get(week % 2).add(ordered.quantities());
            }
        }
        int ordered = hitsOf.get(0).size() + hitsOf.get(1).size();
        if (seen < MIN_WEEKS) {
            return WeekdayReading.none(seen, ordered);
        }
        for (int parity = 0; parity < 2; parity++) {
            if (fortnightly(hitsOf.get(parity).size(), weeksOf[parity], hitsOf.get(1 - parity).size(),
                    weeksOf[1 - parity])) {
                return new WeekdayReading(2, parity == 1, weeksOf[parity], hitsOf.get(parity).size(),
                        average(hitsOf.get(parity)));
            }
        }
        if (ordered >= HABIT_SHARE * seen) {
            List<long[]> hits = new ArrayList<>(hitsOf.get(0));
            hits.addAll(hitsOf.get(1));
            return new WeekdayReading(1, true, seen, ordered, average(hits));
        }
        return WeekdayReading.none(seen, ordered);
    }

    // Orders on most of its own weeks and never on the others. Allowing one stray order made a weekly habit kept six
    // times out of ten read as fortnightly one time in six, which lost half of its orders
    private static boolean fortnightly(int hits, int weeks, int otherHits, int otherWeeks) {
        return hits >= 2 && hits >= FIRM_SHARE * weeks && otherHits == 0 && otherWeeks >= 2;
    }

    private static Optional<Forecast> intermittent(History history, List<DayDemand> past, LocalDate date,
            int sinceLast, Set<DayOfWeek> orderingDays) {
        if (past.size() < MIN_ORDERS) {
            return Optional.empty();
        }
        int dimensions = past.getFirst().quantities().length;
        double[] size = new double[dimensions];
        for (int d = 0; d < dimensions; d++) {
            size[d] = past.getFirst().quantities()[d];
        }
        double interval = 0;
        for (int i = 1; i < past.size(); i++) {
            long gap = ChronoUnit.DAYS.between(past.get(i - 1).date(), past.get(i).date());
            interval = i == 1 ? gap : interval + ALPHA * (gap - interval);
            for (int d = 0; d < dimensions; d++) {
                size[d] += ALPHA * (past.get(i).quantities()[d] - size[d]);
            }
        }
        LocalDate last = past.getLast().date();
        // Or it skipped the order it was due for. A day either way is as likely as the day itself, so the day is a
        // guess: always low confidence (the synthetic study hits about one in three)
        if (!date.equals(due(last, interval, orderingDays)) && !date.equals(due(last, 2 * interval, orderingDays))) {
            return Optional.empty();
        }
        Confidence confidence = Confidence.LOW;
        List<Long> quantities = new ArrayList<>();
        for (double value : size) {
            quantities.add(Math.round(value));
        }
        return Optional.of(new Forecast(history.locationId(), history.customerId(), date, Method.INTERMITTENT,
                confidence, quantities, 0, 0, 0, Math.round(interval * 10) / 10.0, past.getLast().date(), sinceLast));
    }

    // The orders in the weeks the weekday habits are read over
    private static int recentOrders(List<DayDemand> past, LocalDate date) {
        LocalDate from = date.minusWeeks(WEEKDAY_WEEKS);
        int orders = 0;
        for (DayDemand day : past) {
            if (!day.date().isBefore(from)) {
                orders++;
            }
        }
        return orders;
    }

    // The first day anyone orders once that many days have passed since the last order
    private static LocalDate due(LocalDate last, double days, Set<DayOfWeek> orderingDays) {
        LocalDate due = last.plusDays(Math.max(1, Math.round(days)));
        for (int shift = 0; shift < 7 && !orderingDays.contains(due.getDayOfWeek()); shift++) {
            due = due.plusDays(1);
        }
        return due;
    }

    // The orders in the window before the date
    private static List<DayDemand> window(List<DayDemand> days, LocalDate date) {
        LocalDate from = date.minusDays(HISTORY_DAYS);
        List<DayDemand> past = new ArrayList<>();
        for (DayDemand day : days) {
            if (!day.date().isBefore(from) && day.date().isBefore(date)) {
                past.add(day);
            }
        }
        return past;
    }

    private static Set<DayOfWeek> orderingDays(Collection<History> histories, LocalDate date) {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        LocalDate from = date.minusDays(HISTORY_DAYS);
        for (History history : histories) {
            for (DayDemand day : history.days()) {
                if (!day.date().isBefore(from) && day.date().isBefore(date)) {
                    days.add(day.date().getDayOfWeek());
                }
            }
        }
        return days;
    }

    private static List<Long> average(List<long[]> quantities) {
        if (quantities.isEmpty()) {
            return List.of();
        }
        int dimensions = quantities.getFirst().length;
        List<Long> average = new ArrayList<>();
        for (int d = 0; d < dimensions; d++) {
            long sum = 0;
            for (long[] values : quantities) {
                sum += values[d];
            }
            average.add(Math.round((double) sum / quantities.size()));
        }
        return average;
    }

    private static long quantity(long[] quantities, int dimension) {
        return dimension < quantities.length ? quantities[dimension] : 0;
    }
}
