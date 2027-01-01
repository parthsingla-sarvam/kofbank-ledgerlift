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
    void accrualRoundsMicroBrlHalfUpThenTruncatesToPaise() {
        // COBOL BINT: WS-WORK PIC S9(19)V9(06) ROUNDED then MOVE (truncating)
        // to INT-INTEREST PIC S9(15)V99.
        // 54.00 * 0.10 * 1 / 360 = 0.015000 BRL -> 0.01 = 1 paise.
        assertEquals(1L, InterestCalculator.accruePaise(5_400L, 1000, 1, 360));
        // 18.00 * 0.10 * 1 / 360 = 0.005000 BRL -> 0.00 = 0 paise.
        assertEquals(0L, InterestCalculator.accruePaise(1_800L, 1000, 1, 360));
        // 90.00 * 0.10 * 1 / 360 = 0.025000 BRL -> 0.02 = 2 paise.
        assertEquals(2L, InterestCalculator.accruePaise(9_000L, 1000, 1, 360));
        // 0.90 * 0.10 * 1 / 365 = 0.000246... BRL -> 0 paise.
        assertEquals(0L, InterestCalculator.accruePaise(90L, 1000, 1, 365));
        // Exact micro-BRL tie: 1.80 * 0.2857 * 7 / 360 = 0.0099995 BRL.
        // ROUNDED to six decimals gives 0.010000 BRL -> 1 paise.
        assertEquals(1L, InterestCalculator.accruePaise(180L, 2857, 7, 360));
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
        // Large denominator: doubling the remainder would overflow long.
        assertEquals(1L, InterestCalculator.roundHalfUp(5_000_000_000_000_000_000L, Long.MAX_VALUE));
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
        assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.roundHalfUp(-1L, 2L));
    }

    @Test
    void overflowIsRejectedInsteadOfThrowingArithmeticException() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> InterestCalculator.accruePaise(PostingRules.MAX_AMOUNT_PAISE, 1000, 30, 360));
        assertEquals("NUMERIC OVERFLOW", error.getMessage());
    }
}
