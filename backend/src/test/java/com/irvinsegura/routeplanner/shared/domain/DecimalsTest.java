package com.irvinsegura.routeplanner.shared.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class DecimalsTest {

    @Test
    void realAmountsAndQuantitiesPass() {
        assertThat(Decimals.bounded(null)).isTrue();
        assertThat(Decimals.bounded(new BigDecimal("0"))).isTrue();
        assertThat(Decimals.bounded(new BigDecimal("1250.50"))).isTrue();
        assertThat(Decimals.bounded(new BigDecimal("999999999999.999999"))).isTrue();
        assertThat(Decimals.bounded(new BigDecimal("1.500000000000"))).isTrue();
        assertThat(Decimals.bounded(new BigDecimal("1e3"))).isTrue();
    }

    @Test
    @Timeout(1)
    void hugeExponentsAreRefusedAtOnce() {
        assertThat(Decimals.bounded(new BigDecimal("1e999999999"))).isFalse();
        assertThat(Decimals.bounded(new BigDecimal("1e-999999999"))).isFalse();
        assertThat(Decimals.bounded(new BigDecimal("1e13"))).isFalse();
        assertThat(Decimals.bounded(new BigDecimal("0.0000001"))).isFalse();
    }
}
