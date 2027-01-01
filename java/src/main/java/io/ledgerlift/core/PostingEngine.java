package io.ledgerlift.core;

import java.util.List;
import java.util.Objects;

/**
 * Pure in-memory implementation of the {@code BGLPST} posting flow.
 *
 * <p>Order of operations mirrors {@code BGLPST.cbl}: authorize operator,
 * validate postings, validate debit/credit balance, reject duplicate journals,
 * persist the journal, update balances, append the postings log, and mark
 * recovery stages {@code J}, {@code B}, and {@code P}. Crash seams are
 * simulated deterministically through {@link CrashPoint}.</p>
 */
public final class PostingEngine {

    public static final int MAX_POSTINGS = PostingRules.MAX_POSTINGS;
    public static final long MAX_AMOUNT_PAISE = PostingRules.MAX_AMOUNT_PAISE;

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
    private final AuditSink auditSink;
    private final EventSink eventSink;

    public PostingEngine(LedgerState state) {
        this(state, CrashPoint.NONE, null, null);
    }

    public PostingEngine(LedgerState state, CrashPoint crashPoint) {
        this(state, crashPoint, null, null);
    }

    public PostingEngine(LedgerState state, String crashAfter) {
        this(state, CrashPoint.fromEnv(crashAfter), null, null);
    }

    public PostingEngine(LedgerState state, AuditSink auditSink, EventSink eventSink) {
        this(state, CrashPoint.NONE, auditSink, eventSink);
    }

    public PostingEngine(
            LedgerState state,
            CrashPoint crashPoint,
            AuditSink auditSink,
            EventSink eventSink) {
        this.state = Objects.requireNonNull(state, "state");
        this.crashPoint = crashPoint == null ? CrashPoint.NONE : crashPoint;
        this.auditSink = auditSink;
        this.eventSink = eventSink;
    }

    public LedgerState state() {
        return state;
    }

    public CrashPoint crashPoint() {
        return crashPoint;
    }

    public PostingEngine withCrashPoint(CrashPoint point) {
        return new PostingEngine(state, point, auditSink, eventSink);
    }

    /**
     * C2 contract (tested-only; see docs/PROOF.md): invalid postings, invalid
     * GL, invalid debit/credit, non-positive or out-of-range amounts, overflow,
     * and unbalanced journals are rejected with rc 20.
     */
    //@ ensures !\result.accepted() ==> "20".equals(\result.rc()) || "35".equals(\result.rc());
    //@ ensures \result.accepted() ==> journal != null && 1 <= journal.postings().size() && journal.postings().size() <= 50;
    public ValidationResult validate(Journal journal) {
        if (journal == null) {
            return ValidationResult.reject("JOURNAL REQUIRED");
        }
        List<Posting> postings = journal.postings();
        if (!PostingRules.validPostingCount(postings.size())) {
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
            if (!PostingRules.validDc(posting.dc())) {
                error = "INVALID DEBIT CREDIT";
            }
            if (!PostingRules.positiveAmount(posting.amountPaise())) {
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

    /**
     * S1/C3/C4/C6 contract (tested-only; see docs/PROOF.md): authorization is
     * checked before any mutation; an accepted journal is persisted before
     * balances and log, writes one postings-log line per posting, and emits
     * exactly one audit and one event record. Rejected or unauthorized
     * journals leave state and sinks unchanged.
     */
    //@ ensures \result.accepted() ==> state.hasJournal(journal.journalId());
    //@ ensures \result.accepted() ==> state.postingsLog().size() >= journal.postings().size();
    //@ ensures !\result.accepted() ==> !state.hasJournal(journal.journalId()) || "22".equals(\result.rc()) || "90".equals(\result.rc());
    public ValidationResult post(Journal journal) {
        // S1: reject unauthorized requests before any journal, balance,
        // postings-log, audit, or event mutation.
        ValidationResult authorization = AuthorizationGuard.authorize(journal);
        if (!authorization.accepted()) {
            return authorization;
        }
        ValidationResult validation = validate(journal);
        if (!validation.accepted()) {
            return validation;
        }
        if (!PostingRules.duplicateCheckPasses(state.hasJournal(journal.journalId()))) {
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
        emitAccepted(journal);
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
            long delta = PostingRules.signedDelta(
                    gl.type(), posting.dc(), posting.amountPaise());

            AccountBalance existing = state.balance(posting.entity());
            if (existing == null) {
                long ledger = delta;
                state.putBalance(new AccountBalance(
                        posting.entity(),
                        ledger,
                        PostingRules.availablePaise(ledger, 0L),
                        0L,
                        posting.currency(),
                        journal.bizDate(),
                        PostingRules.nextSequence(0L)));
            } else {
                long ledger = Math.addExact(existing.ledgerPaise(), delta);
                long available = PostingRules.availablePaise(ledger, existing.blockedPaise());
                state.putBalance(new AccountBalance(
                        existing.accountId(),
                        ledger,
                        available,
                        existing.blockedPaise(),
                        existing.currency(),
                        journal.bizDate(),
                        PostingRules.nextSequence(existing.sequence())));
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

    private void emitAccepted(Journal journal) {
        if (auditSink == null && eventSink == null) {
            return;
        }
        String operator = trim(journal.operator());
        String txnId = trim(journal.txnId());
        if (auditSink != null) {
            auditSink.emit(new AuditRecord(
                    operator,
                    "TXN.POST",
                    txnId,
                    trim(journal.corr()),
                    "",
                    "POSTED",
                    "00"));
        }
        if (eventSink != null) {
            long debitTotal = 0L;
            String currency = "";
            for (Posting posting : journal.postings()) {
                if (posting == null) {
                    continue;
                }
                if (currency.isEmpty()) {
                    currency = trim(posting.currency());
                }
                if (posting.dc() == 'D') {
                    debitTotal = Math.addExact(debitTotal, posting.amountPaise());
                }
            }
            eventSink.emit(new EventRecord(
                    "TRANSACTION.POSTED.v1",
                    txnId,
                    txnId + "|POSTED|" + PostingLogEntry.formatAmount(debitTotal) + "|" + currency));
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
