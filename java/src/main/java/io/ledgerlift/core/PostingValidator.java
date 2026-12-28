package io.ledgerlift.core;

import java.util.Set;

/**
 * Pure validation of the posting rules from upstream {@code BGLPST}.
 *
 * <p>This class performs no I/O and does not mutate balances. It is the first
 * slice of the verified posting core.</p>
 */
public final class PostingValidator {

    public static final int MAX_POSTINGS = 50;

    public ValidationResult validate(Journal journal, Set<String> validGlCodes) {
        if (journal == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        if (validGlCodes == null) {
            return ValidationResult.reject("CHART OF ACCOUNTS REQUIRED");
        }

        var postings = journal.postings();
        if (postings.isEmpty() || postings.size() > MAX_POSTINGS) {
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
            if (posting.dc() != 'D' && posting.dc() != 'C') {
                return ValidationResult.reject("INVALID DEBIT CREDIT");
            }
            if (posting.amountPaise() <= 0L) {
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

        if (debits != credits) {
            return ValidationResult.reject("DEBIT CREDIT MISMATCH");
        }
        return ValidationResult.ok();
    }
}
