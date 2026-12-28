package io.ledgerlift.core;

import java.util.List;
import java.util.Objects;

/**
 * Pure in-memory implementation of the {@code BGLPST} posting flow.
 *
 * <p>Order of operations mirrors {@code BGLPST.cbl}: validate postings, validate
 * debit/credit balance, reject duplicate journals, persist the journal, update
 * balances, append the postings log, and mark recovery stages {@code J}, {@code B},
 * and {@code P}. Crash seams are simulated deterministically through
 * {@link CrashPoint}.</p>
 */
public final class PostingEngine {

    public static final int MAX_POSTINGS = 50;

    public enum CrashPoint {
        NONE(null),
        AFTER_JOURNAL("AFTER-JRN"),
        AFTER_BALANCES("AFTER-BAL"),
        AFTER_POSTINGS("AFTER-PST");

        private final String envValue;

        CrashPoint(String envValue) {
            this.envValue = envValue;
        }

        public String envValue() {
            return envValue;
        }

        public static CrashPoint fromEnv(String value) {
            if (value == null || value.isBlank()) {
                return NONE;
            }
            String normalized = value.trim();
            for (CrashPoint point : values()) {
                if (point.envValue != null && point.envValue.equals(normalized)) {
                    return point;
                }
            }
            return NONE;
        }
    }

    private final LedgerState state;
    private final CrashPoint crashPoint;

    public PostingEngine(LedgerState state) {
        this(state, CrashPoint.NONE);
    }

    public PostingEngine(LedgerState state, CrashPoint crashPoint) {
        this.state = Objects.requireNonNull(state, "state");
        this.crashPoint = crashPoint == null ? CrashPoint.NONE : crashPoint;
    }

    public PostingEngine(LedgerState state, String crashAfter) {
        this(state, CrashPoint.fromEnv(crashAfter));
    }

    public LedgerState state() {
        return state;
    }

    public CrashPoint crashPoint() {
        return crashPoint;
    }

    public PostingEngine withCrashPoint(CrashPoint point) {
        return new PostingEngine(state, point);
    }

    public ValidationResult validate(Journal journal) {
        if (journal == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        List<Posting> postings = journal.postings();
        if (postings.isEmpty() || postings.size() > MAX_POSTINGS) {
            return ValidationResult.reject("INVALID POSTING COUNT");
        }
        if (!state.hasChartOfAccounts()) {
            return new ValidationResult("35", "CHART OF ACCOUNTS MISSING");
        }

        // BGLPST does not short-circuit its posting loop: the last error wins.
        String error = null;
        for (Posting posting : postings) {
            if (posting == null) {
                error = "POSTING REQUIRED";
                continue;
            }
            if (!state.hasGlAccount(posting.glCode())) {
                error = "UNKNOWN GL ACCOUNT";
            }
            if (posting.dc() != 'D' && posting.dc() != 'C') {
                error = "INVALID DEBIT CREDIT";
            }
            if (posting.amountPaise() <= 0L) {
                error = "AMOUNT MUST BE POSITIVE";
            }
        }
        if (error != null) {
            return ValidationResult.reject(error);
        }

        long debits = 0L;
        long credits = 0L;
        for (Posting posting : postings) {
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

    public ValidationResult post(Journal journal) {
        ValidationResult validation = validate(journal);
        if (!validation.accepted()) {
            return validation;
        }
        if (state.hasJournal(journal.journalId())) {
            return new ValidationResult("22", "JOURNAL ALREADY WRITTEN");
        }

        // Journal-first: persist the journal before touching balances or the log.
        state.appendJournal(journal);
        state.markStage(journal.journalId(), 'J');
        if (crashPoint == CrashPoint.AFTER_JOURNAL) {
            return new ValidationResult("90", "SIMULATED CRASH AFTER JOURNAL");
        }

        updateBalances(journal);
        state.markStage(journal.journalId(), 'B');
        if (crashPoint == CrashPoint.AFTER_BALANCES) {
            return new ValidationResult("90", "SIMULATED CRASH AFTER BALANCES");
        }

        appendPostings(journal);
        state.markStage(journal.journalId(), 'P');
        if (crashPoint == CrashPoint.AFTER_POSTINGS) {
            return new ValidationResult("90", "SIMULATED CRASH AFTER POSTINGS");
        }
        return ValidationResult.ok();
    }

    public ValidationResult recover(Journal journal) {
        if (journal == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        return recover(journal.journalId());
    }

    public ValidationResult recover(String journalId) {
        if (journalId == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        Journal journal = state.journal(journalId);
        if (journal == null) {
            return ValidationResult.reject("NO DURABLE EFFECT SAFE TO RETRY");
        }

        Character stage = state.stage(journalId);
        if (stage != null && stage == 'P') {
            return ValidationResult.ok();
        }
        if (stage != null && stage == 'B') {
            appendMissingPostings(journal);
            state.markStage(journalId, 'P');
            return ValidationResult.ok();
        }

        // Stage J, blank, or unknown: replay balances, then finish the log.
        updateBalances(journal);
        state.markStage(journalId, 'B');
        appendMissingPostings(journal);
        state.markStage(journalId, 'P');
        return ValidationResult.ok();
    }

    private void updateBalances(Journal journal) {
        for (Posting posting : journal.postings()) {
            if (posting == null || isBlank(posting.entity())) {
                continue;
            }
            GlAccount gl = state.glAccount(posting.glCode());
            if (gl == null) {
                continue;
            }
            long delta = posting.amountPaise();
            if (gl.type() == 'A' && posting.dc() == 'C') {
                delta = -delta;
            }
            if (gl.type() == 'L' && posting.dc() == 'D') {
                delta = -delta;
            }

            AccountBalance existing = state.balance(posting.entity());
            if (existing == null) {
                long ledger = delta;
                state.putBalance(new AccountBalance(
                        posting.entity(),
                        ledger,
                        ledger,
                        0L,
                        posting.currency(),
                        journal.bizDate(),
                        1L));
            } else {
                long ledger = Math.addExact(existing.ledgerPaise(), delta);
                long available = ledger - existing.blockedPaise();
                state.putBalance(new AccountBalance(
                        existing.accountId(),
                        ledger,
                        available,
                        existing.blockedPaise(),
                        existing.currency(),
                        journal.bizDate(),
                        existing.sequence() + 1L));
            }
        }
    }

    private void appendPostings(Journal journal) {
        for (Posting posting : journal.postings()) {
            if (posting == null) {
                continue;
            }
            state.appendPosting(PostingLogEntry.fromPosting(posting, journal));
        }
    }

    private void appendMissingPostings(Journal journal) {
        int existing = (int) Math.min(Integer.MAX_VALUE, state.countPostingsForJournal(journal.journalId()));
        List<Posting> postings = journal.postings();
        for (int i = existing; i < postings.size(); i++) {
            Posting posting = postings.get(i);
            if (posting == null) {
                continue;
            }
            state.appendPosting(PostingLogEntry.fromPosting(posting, journal));
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
