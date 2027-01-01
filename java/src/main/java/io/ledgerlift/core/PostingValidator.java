package io.ledgerlift.core;

import java.util.Set;

/**
 * Pure validation of the posting rules from upstream {@code BGLPST}.
 *
 * <p>This class performs no I/O and does not mutate balances. It is the first
 * slice of the verified posting core.</p>
 */
public final class PostingValidator {

    public static final int MAX_POSTINGS = PostingRules.MAX_POSTINGS;
    public static final long MAX_AMOUNT_PAISE = PostingRules.MAX_AMOUNT_PAISE;

    /**
     * C2/S3 contract (tested-only; see docs/PROOF.md): invalid count, GL,
     * debit/credit flag, non-positive amount, overflow, out-of-range amount,
     * or unbalanced totals are rejected with rc 20 and no state mutation. The
     * pure double-entry rule predicate is proved in proofs/ProofSuite.java.
     */
    //@ ensures !\result.accepted() ==> "20".equals(\result.rc());
    //@ ensures journal != null && validGlCodes != null && \result.accepted()
    //@     ==> 1 <= journal.postings().size() && journal.postings().size() <= 50;
    //@ ensures journal != null && validGlCodes != null && \result.accepted()
    //@     ==> (\forall int i; 0 <= i && i < journal.postings().size();
    //@          journal.postings().get(i) != null
    //@          && journal.postings().get(i).amountPaise() > 0L
    //@          && journal.postings().get(i).amountPaise() <= 99999999999999999L);
    public ValidationResult validate(Journal journal, Set<String> validGlCodes) {
        if (journal == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        if (validGlCodes == null) {
            return ValidationResult.reject("CHART OF ACCOUNTS REQUIRED");
        }

        var postings = journal.postings();
        if (!PostingRules.validPostingCount(postings.size())) {
            return ValidationResult.reject("INVALID POSTING COUNT");
        }

        long debits = 0L;
        long credits = 0L;
        for (Posting posting : postings) {
            if (posting == null) {
                return ValidationResult.reject("POSTING REQUIRED");
            }
            if (!validGlCodes.contains(posting.glCode())) {
                return ValidationResult.reject("UNKNOWN GL ACCOUNT");
            }
            if (!PostingRules.validDc(posting.dc())) {
                return ValidationResult.reject("INVALID DEBIT CREDIT");
            }
            if (!PostingRules.positiveAmount(posting.amountPaise())) {
                return ValidationResult.reject("AMOUNT MUST BE POSITIVE");
            }
            try {
                if (posting.dc() == 'D') {
                    debits = Math.addExact(debits, posting.amountPaise());
                } else {
                    credits = Math.addExact(credits, posting.amountPaise());
                }
            } catch (ArithmeticException overflow) {
                return ValidationResult.reject("AMOUNT OVERFLOW");
            }
        }
        for (Posting posting : postings) {
            if (!PostingRules.amountWithinMaximum(posting.amountPaise())) {
                return ValidationResult.reject("AMOUNT EXCEEDS MAXIMUM");
            }
        }

        if (!PostingRules.doubleEntryBalanced(debits, credits)) {
            return ValidationResult.reject("DEBIT CREDIT MISMATCH");
        }
        return ValidationResult.ok();
    }
}
