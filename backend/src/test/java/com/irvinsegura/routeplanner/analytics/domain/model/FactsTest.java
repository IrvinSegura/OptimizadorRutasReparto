package com.irvinsegura.routeplanner.analytics.domain.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.irvinsegura.routeplanner.analytics.domain.model.Facts.Measured;
import com.irvinsegura.routeplanner.analytics.domain.model.Facts.Rates;
import com.irvinsegura.routeplanner.shared.domain.TimeWindow;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

class FactsTest {

    private static final long HOUR = 3600;

    @Test
    void aDeliveryIsOnTimeUntilTheLastWindowClosesPlusTheTolerance() {
        List<TimeWindow> windows = List.of(TimeWindow.parse("08:00-11:00"), TimeWindow.parse("16:00-18:00"));
        // Early is on time: the driver waits
        assertThat(Facts.onTime(7 * HOUR, windows, 0)).isTrue();
        // Between windows still counts, the store receives later that day
        assertThat(Facts.onTime(13 * HOUR, windows, 0)).isTrue();
        assertThat(Facts.onTime(18 * HOUR + 600, windows, 900)).isTrue();
        assertThat(Facts.onTime(18 * HOUR + 901, windows, 900)).isFalse();
        // A store that receives at any time is never late
        assertThat(Facts.onTime(23 * HOUR, List.of(), 0)).isTrue();
    }

    @Test
    void theOdometerWinsOverTheGpsUnlessItIsATypo() {
        assertThat(Facts.driven(1200, 1260, OptionalLong.of(58_400))).isEqualTo(new Measured(60_000, "ODOMETER"));
        // One reading missing, going backwards or a jump of thousands of km: the GPS says it better
        assertThat(Facts.driven(1200, null, OptionalLong.of(58_400))).isEqualTo(new Measured(58_400, "GPS"));
        assertThat(Facts.driven(1260, 1200, OptionalLong.of(58_400))).isEqualTo(new Measured(58_400, "GPS"));
        assertThat(Facts.driven(1200, 12_600, OptionalLong.of(58_400))).isEqualTo(new Measured(58_400, "GPS"));
        assertThat(Facts.driven(null, null, OptionalLong.empty())).isNull();
    }

    @Test
    void aRouteCostsItsFixedPartPlusKilometersAndHours() {
        // 500 fixed, 60 km at 8.50 and 7.5 h at 90.00
        assertThat(Facts.cost(60_000, 27_000, new Rates(50_000, 850, 9_000))).isEqualTo(50_000 + 51_000 + 67_500);
    }

    @Test
    void utilizationIsTheFullestDimension() {
        List<List<Long>> loads = List.of(List.of(25_000L, 12L), List.of(25_000L, 12L), List.of(25_000L, 6L));
        assertThat(Facts.utilization(loads, List.of(100_000L, 36L))).isEqualTo(0.8333333333333334);
        // A dimension the vehicle has no capacity in does not count
        assertThat(Facts.utilization(loads, List.of(100_000L, 0L))).isEqualTo(0.75);
        assertThat(Facts.utilization(loads, List.of(0L, 0L))).isNull();
    }

    @Test
    void theEtaErrorIsTheArrivalAgainstTheFirstEstimate() {
        Instant eta = Instant.parse("2026-11-13T15:00:00Z");
        assertThat(Facts.etaError(eta.plusSeconds(600), eta)).isEqualTo(600);
        assertThat(Facts.etaError(eta.minusSeconds(300), eta)).isEqualTo(-300);
        // Without either there is nothing to compare
        assertThat(Facts.etaError(null, eta)).isNull();
        assertThat(Facts.etaError(eta, null)).isNull();
    }
}
