package io.ledgerlift.core;

/**
 * Pure Java model of the {@code BINT} accrual rule used by the P1 mutation
 * target "change interest rounding on ties".
 *
 * <p>Upstream {@code BINT} {@code DO-ACCRUE} computes
 * {@code WS-WORK ROUNDED = INT-AMOUNT * WS-RATE * INT-DAYS / INT-BASIS} where
 * {@code WS-WORK} has six decimal places (BRL), and then moves that value to
 * {@code INT-INTEREST} ({@code PIC S9(15)V99}) without {@code ROUNDED}, which
 * truncates to two decimal places (paise). This model mirrors that behaviour in
 * integer arithmetic: the exact micro-BRL value is rounded half-up to six
 * decimal places (ROUNDED default mode), then truncated to paise.</p>
 */
public final class InterestCalculator {

    public static final int MAX_RATE_BPS = 99999;

    private InterestCalculator() {
    }

    /**
     * Accrues simple interest in paise for a non-negative principal.
     *
     * <p>C8 contract (tested-only; see docs/PROOF.md). Example: principal
     * 5400 paise (54.00 BRL), rate 1000 bps, 1 day, basis 360 gives
     * 54.00 * 0.10 * 1 / 360 = 0.015000 BRL; after the COBOL MOVE without
     * ROUNDED to {@code PIC S9(15)V99} the interest is 0.01 BRL = 1 paise.</p>
     */
    //@ requires principalPaise >= 0L && principalPaise <= 99999999999999999L;
    //@ requires rateBps >= 0 && rateBps <= 99999;
    //@ requires days > 0 && days <= 99999;
    //@ requires basis == 360 || basis == 365;
    //@ ensures \result >= 0L;
    public static long accruePaise(long principalPaise, int rateBps, int days, int basis) {
        if (principalPaise < 0L || principalPaise > PostingRules.MAX_AMOUNT_PAISE) {
            throw new IllegalArgumentException("AMOUNT OUT OF RANGE");
        }
        if (rateBps < 0 || rateBps > MAX_RATE_BPS) {
            throw new IllegalArgumentException("RATE OUT OF RANGE");
        }
        if (days <= 0) {
            throw new IllegalArgumentException("DAYS MUST BE POSITIVE");
        }
        if (basis != 360 && basis != 365) {
            throw new IllegalArgumentException("BASIS MUST BE 360 OR 365");
        }
        long microBrl;
        try {
            long numerator = Math.multiplyExact(
                    Math.multiplyExact(principalPaise, (long) rateBps), (long) days);
            microBrl = roundHalfUp(numerator, (long) basis);
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("NUMERIC OVERFLOW");
        }
        return microBrl / 10000L;
    }

    /**
     * Rounds {@code numerator / denominator} to the nearest integer, with an
     * exact half rounded up (away from zero for non-negative values).
     */
    //@ requires numerator >= 0L;
    //@ requires denominator > 0L;
    //@ ensures \result == numerator / denominator
    //@     + ((numerator % denominator >= denominator - (numerator % denominator)) ? 1L : 0L);
    public static long roundHalfUp(long numerator, long denominator) {
        if (numerator < 0L) {
            throw new IllegalArgumentException("NUMERATOR MUST NOT BE NEGATIVE");
        }
        if (denominator <= 0L) {
            throw new IllegalArgumentException("DENOMINATOR MUST BE POSITIVE");
        }
        long quotient = numerator / denominator;
        long remainder = numerator % denominator;
        if (remainder >= denominator - remainder) {
            return quotient + 1L;
        }
        return quotient;
    }
}
