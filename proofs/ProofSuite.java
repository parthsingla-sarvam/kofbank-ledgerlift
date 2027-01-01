import io.ledgerlift.core.InterestCalculator;
import io.ledgerlift.core.PostingRules;

/**
 * Proof-carrying posting rule suite checked by OpenJML.
 *
 * <p>Each method states the JML contract for one frozen property from
 * docs/PROPERTIES.md and delegates to the same {@link PostingRules} helpers
 * used by the production posting validator, posting engine, and authorization
 * guard.</p>
 */
public class ProofSuite {

    private ProofSuite() {
    }

    /** C1: a journal is accepted by the balance rule iff debits equal credits. */
    //@ ensures \result <==> (debits == credits);
    public static boolean c1DoubleEntry(long debits, long credits) {
        return PostingRules.doubleEntryBalanced(debits, credits);
    }

    /** C2: posting count, positive amount, and debit/credit flag rules. */
    //@ ensures \result <==> (count >= 1 && count <= 50
    //@     && amount > 0L && amount <= 99999999999999999L
    //@     && (dc == 'D' || dc == 'C'));
    public static boolean c2PostingValidation(int count, long amount, char dc) {
        return PostingRules.validPostingCount(count)
                && PostingRules.validAmount(amount)
                && PostingRules.validDc(dc);
    }

    /** C2/S3: exact PIC S9(15)V99 maximum boundary in paise. */
    //@ ensures \result <==> (amount <= 99999999999999999L);
    public static boolean c2AmountWithinMaximum(long amount) {
        return PostingRules.amountWithinMaximum(amount);
    }

    /** C4: duplicate journal check rejects when the journal ID already exists. */
    //@ ensures \result <==> !journalAlreadyExists;
    public static boolean c4DuplicateCheckPasses(boolean journalAlreadyExists) {
        return PostingRules.duplicateCheckPasses(journalAlreadyExists);
    }

    /** C5: asset credit and liability debit decrease; all other pairs increase. */
    //@ requires dc == 'D' || dc == 'C';
    //@ requires amount >= 0L && amount <= 99999999999999999L;
    //@ ensures ((glType == 'A' && dc == 'C') || (glType == 'L' && dc == 'D')) ==> \result == -amount;
    //@ ensures !((glType == 'A' && dc == 'C') || (glType == 'L' && dc == 'D')) ==> \result == amount;
    public static long c5SignedDelta(char glType, char dc, long amount) {
        return PostingRules.signedDelta(glType, dc, amount);
    }

    /** C5: available balance equals ledger balance minus blocked amount. */
    //@ requires blocked >= 0L && blocked <= 9223372036854775807L;
    //@ requires ledger >= -9223372036854775807L + blocked && ledger <= 9223372036854775807L;
    //@ ensures \result == ledger - blocked;
    public static long c5AvailablePaise(long ledger, long blocked) {
        return PostingRules.availablePaise(ledger, blocked);
    }

    /** C5: balance sequence increments by one. */
    //@ requires sequence < 9223372036854775807L;
    //@ ensures \result == sequence + 1L;
    public static long c5NextSequence(long sequence) {
        return PostingRules.nextSequence(sequence);
    }

    /** S1: authorization requires a present operator and an allowed role. */
    //@ ensures \result <==> (operatorPresent && roleAllowed);
    public static boolean s1Authorized(boolean operatorPresent, boolean roleAllowed) {
        return PostingRules.authorized(operatorPresent, roleAllowed);
    }

    /** C8 (P1): exact half-paise ties round up (half-up, away from zero). */
    //@ requires numerator >= 0L;
    //@ requires denominator > 0L && denominator <= 4611686018427387903L;
    //@ ensures \result == numerator / denominator
    //@     + ((2L * (numerator % denominator) >= denominator) ? 1L : 0L);
    public static long c8RoundHalfUp(long numerator, long denominator) {
        return InterestCalculator.roundHalfUp(numerator, denominator);
    }
}
