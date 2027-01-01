package io.ledgerlift.core;

/**
 * Pure posting rule predicates shared by the validator, the posting engine,
 * and the authorization boundary.
 *
 * <p>Each predicate carries a JML contract and is checked by OpenJML through
 * {@code proofs/ProofSuite.java}. Keeping the rules in primitive-only helpers
 * makes the proof obligations tractable while the rest of the core calls the
 * same code that is proved.</p>
 */
public final class PostingRules {

    public static final int MAX_POSTINGS = 50;
    public static final long MAX_AMOUNT_PAISE = 99999999999999999L;

    private PostingRules() {
    }

    /** C2: posting count must be between 1 and 50 inclusive. */
    //@ ensures \result <==> (count >= 1 && count <= 50);
    public static boolean validPostingCount(int count) {
        return count >= 1 && count <= MAX_POSTINGS;
    }

    /** C2/S3: amount must be strictly positive. */
    //@ ensures \result <==> (amount > 0L);
    public static boolean positiveAmount(long amount) {
        return amount > 0L;
    }

    /** S3: amount must not exceed the PIC S9(15)V99 maximum in paise. */
    //@ ensures \result <==> (amount <= 99999999999999999L);
    public static boolean amountWithinMaximum(long amount) {
        return amount <= MAX_AMOUNT_PAISE;
    }

    /** C2/S3: amount must be positive and within the PIC S9(15)V99 maximum. */
    //@ ensures \result <==> (amount > 0L && amount <= 99999999999999999L);
    public static boolean validAmount(long amount) {
        return positiveAmount(amount) && amountWithinMaximum(amount);
    }

    /** C2: debit/credit flag must be {@code D} or {@code C}. */
    //@ ensures \result <==> (dc == 'D' || dc == 'C');
    public static boolean validDc(char dc) {
        return dc == 'D' || dc == 'C';
    }

    /** C1: double-entry balance holds exactly when debits equal credits. */
    //@ ensures \result <==> (debits == credits);
    public static boolean doubleEntryBalanced(long debits, long credits) {
        return debits == credits;
    }

    /**
     * C5: asset credit and liability debit decrease the balance; all other
     * combinations increase it.
     */
    //@ requires dc == 'D' || dc == 'C';
    //@ requires amount >= 0L && amount <= 99999999999999999L;
    //@ ensures ((glType == 'A' && dc == 'C') || (glType == 'L' && dc == 'D')) ==> \result == -amount;
    //@ ensures !((glType == 'A' && dc == 'C') || (glType == 'L' && dc == 'D')) ==> \result == amount;
    public static long signedDelta(char glType, char dc, long amount) {
        long delta = amount;
        if (glType == 'A' && dc == 'C') {
            delta = -delta;
        }
        if (glType == 'L' && dc == 'D') {
            delta = -delta;
        }
        return delta;
    }

    /** C5: available balance is ledger balance minus blocked amount. */
    //@ requires blocked >= 0L && blocked <= 9223372036854775807L;
    //@ requires ledger >= -9223372036854775807L + blocked && ledger <= 9223372036854775807L;
    //@ ensures \result == ledger - blocked;
    public static long availablePaise(long ledger, long blocked) {
        return ledger - blocked;
    }

    /** C5: balance sequence increments by one per posting update. */
    //@ requires sequence < 9223372036854775807L;
    //@ ensures \result == sequence + 1L;
    public static long nextSequence(long sequence) {
        return sequence + 1L;
    }

    /** C4: a journal may be accepted only when its ID is not already written. */
    //@ ensures \result <==> !journalAlreadyExists;
    public static boolean duplicateCheckPasses(boolean journalAlreadyExists) {
        return !journalAlreadyExists;
    }

    /** S1: a posting is authorized only with an operator present and an allowed role. */
    //@ ensures \result <==> (operatorPresent && roleAllowed);
    public static boolean authorized(boolean operatorPresent, boolean roleAllowed) {
        return operatorPresent && roleAllowed;
    }
}
