package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class InterestCalculatorTest {

    @Test
    void baselineAccrualMatchesCobolBint() {
        // BINT test: 10000.00 * 0.10 * 30 / 360 = 83.33 -> 8333 paise.
        assertEquals(8_333L, InterestCalculator.accruePaise(1_000_000L, 1000, 30, 360));
    }

    @Test
    void exactHalfPaiseTiesRoundHalfUp() {
        // 5400 paise * 1000 bps * 1 day / (10000 * 360) = 1.5 paise -> 2.
        assertEquals(2L, InterestCalculator.accruePaise(5_400L, 1000, 1, 360));
        // 1800 paise * 1000 bps * 1 day / 3,600,000 = 0.5 paise -> 1.
        assertEquals(1L, InterestCalculator.accruePaise(1_800L, 1000, 1, 360));
        // 9000 paise * 1000 bps * 1 day / 3,600,000 = 2.5 paise -> 3.
        assertEquals(3L, InterestCalculator.accruePaise(9_000L, 1000, 1, 360));
        // 90 paise * 1000 bps * 1 day / 3,650,000 = 0.0246 -> 0.
        assertEquals(0L, InterestCalculator.accruePaise(90L, 1000, 1, 365));
    }

    @Test
    void roundHalfUpHandlesTiesAndNeighbours() {
        assertEquals(1L, InterestCalculator.roundHalfUp(1L, 2L));
        assertEquals(2L, InterestCalculator.roundHalfUp(3L, 2L));
        assertEquals(1L, InterestCalculator.roundHalfUp(2L, 4L));
        assertEquals(2L, InterestCalculator.roundHalfUp(6L, 4L));
        assertEquals(1L, InterestCalculator.roundHalfUp(149L, 100L));
        assertEquals(2L, InterestCalculator.roundHalfUp(150L, 100L));
        assertEquals(1L, InterestCalculator.roundHalfUp(1499L, 1000L));
        assertEquals(2L, InterestCalculator.roundHalfUp(1500L, 1000L));
        assertEquals(0L, InterestCalculator.roundHalfUp(0L, 36000L));
    }

    @Test
    void invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.accruePaise(-1L, 1000, 30, 360));
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.accruePaise(10_000L, -1, 30, 360));
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.accruePaise(10_000L, 100000, 30, 360));
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.accruePaise(10_000L, 1000, 0, 360));
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.accruePaise(10_000L, 1000, 30, 300));
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.roundHalfUp(1L, 0L));
    }
}
