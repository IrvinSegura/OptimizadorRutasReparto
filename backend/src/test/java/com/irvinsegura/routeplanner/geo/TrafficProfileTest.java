package com.irvinsegura.routeplanner.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.irvinsegura.routeplanner.geo.TrafficProfile.DayKind;
import com.irvinsegura.routeplanner.geo.TrafficProfile.Factor;
import java.time.DayOfWeek;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrafficProfileTest {

    @Test
    void aLegTakesTheFactorOfTheHourItStarts() {
        TrafficProfile profile = TrafficProfile.of(List.of(new Factor(DayKind.WEEKDAY, 7, 1.5, 40),
                new Factor(DayKind.WEEKDAY, 16, 1.25, 30)));
        double[] tuesday = profile.hourly(DayOfWeek.TUESDAY);

        assertThat(TrafficProfile.scaled(600, tuesday, 7 * 3600)).isEqualTo(900);
        // 8:59 is still rush hour; 9:00 is the next band, which was not learned
        assertThat(TrafficProfile.scaled(600, tuesday, 9 * 3600 - 1)).isEqualTo(900);
        assertThat(TrafficProfile.scaled(600, tuesday, 9 * 3600)).isEqualTo(600);
        assertThat(TrafficProfile.scaled(600, tuesday, 19 * 3600 + 1800)).isEqualTo(750);
        // Past midnight wraps to the early hours
        assertThat(TrafficProfile.scaled(600, tuesday, 24 * 3600 + 7 * 3600)).isEqualTo(900);
        // Another kind of day, or none at all, drives at the engine's times
        assertThat(TrafficProfile.scaled(600, profile.hourly(DayOfWeek.SATURDAY), 7 * 3600)).isEqualTo(600);
        assertThat(TrafficProfile.scaled(600, null, 7 * 3600)).isEqualTo(600);
        assertThat(profile.neutral()).isFalse();
        assertThat(TrafficProfile.NEUTRAL.neutral()).isTrue();
    }

    @Test
    void bandsCoverTheWholeDay() {
        assertThat(TrafficProfile.bandOf(0)).isZero();
        assertThat(TrafficProfile.bandOf(6)).isZero();
        assertThat(TrafficProfile.bandOf(8)).isEqualTo(7);
        assertThat(TrafficProfile.bandOf(15)).isEqualTo(13);
        assertThat(TrafficProfile.bandOf(23)).isEqualTo(20);
        assertThat(TrafficProfile.bandEnd(20)).isEqualTo(24);
        assertThat(TrafficProfile.bandEnd(7)).isEqualTo(9);
        assertThatThrownBy(() -> TrafficProfile.bandEnd(8)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hourlyFactorsAreACopy() {
        TrafficProfile profile = TrafficProfile.of(List.of(new Factor(DayKind.WEEKDAY, 7, 1.5, 40)));
        profile.hourly(DayOfWeek.MONDAY)[7] = 9;

        assertThat(profile.hourly(DayOfWeek.MONDAY)[7]).isEqualTo(1.5);
    }
}
