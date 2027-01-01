package io.ledgerlift.core;

/**
 * Pure Java model of the {@code BINT} accrual rule used by the P1 mutation
 * target "change interest rounding on ties".
 *
 * <p>The COBOL engine uses {@code COMPUTE ... ROUNDED} on the exact rational
 * {@code amount * (bps / 10000) * days / basis}. This model uses integer paise
 * arithmetic and rounds exact half-paise ties away from zero (half-up), which
 * matches GnuCOBOL {@code ROUNDED} for non-negative interest.</p>
 */
public final class InterestCalculator {

    public static final int MAX_RATE_BPS = 99999;

    private InterestCalculator() {
    }

    /**
     * Accrues simple interest in paise for a non-negative principal.
     *
     * <p>C8 contract (tested-only; see docs/PROOF.md). Tie example:
     * principal 5400 paise, rate 1000 bps, 1 day, basis 360 gives
     * 5400 * 1000 / 3,600,000 = 1.5 paise, rounded half-up to 2 paise.</p>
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
        long numerator = Math.multiplyExact(Math.multiplyExact(principalPaise, (long) rateBps), (long) days);
        long denominator = 10000L * (long) basis;
        return roundHalfUp(numerator, denominator);
    }

    /**
     * Rounds {@code numerator / denominator} to the nearest integer, with an
     * exact half rounded up (away from zero for non-negative values).
     */
    //@ requires numerator >= 0L;
    //@ requires denominator > 0L && denominator <= 4611686018427387903L;
    //@ ensures \result == numerator / denominator
    //@     + ((2L * (numerator % denominator) >= denominator) ? 1L : 0L);
    public static long roundHalfUp(long numerator, long denominator) {
        if (denominator <= 0L) {
            throw new IllegalArgumentException("DENOMINATOR MUST BE POSITIVE");
        }
        long quotient = numerator / denominator;
        long remainder = numerator % denominator;
        if (remainder * 2L >= denominator) {
            return quotient + 1L;
        }
        return quotient;
    }
}
