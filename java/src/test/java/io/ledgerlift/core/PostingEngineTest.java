package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PostingEngineTest {

    private static final String JOURNAL_ID = "J00000000001";
    private static final String JOURNAL_ID_2 = "J00000000002";
    private static final String BIZ_DATE = "20261002";
    private static final String ENTITY_A = "A00000000001";
    private static final String ENTITY_B = "A00000000002";

    private static LedgerState stateWithAccounts() {
        LedgerState state = new LedgerState();
        state.addGlAccount(new GlAccount("1000", "Cash", 'A', 'A'));
        state.addGlAccount(new GlAccount("2000", "Customer Deposits", 'L', 'A'));
        state.addGlAccount(new GlAccount("3000", "Equity", 'E', 'A'));
        state.addGlAccount(new GlAccount("4000", "Revenue", 'R', 'A'));
        return state;
    }

    private static Journal journal(String journalId, Posting... postings) {
        return new Journal(
                journalId,
                "T00000000001",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR1",
                "REQ1",
                List.of(postings));
    }

    private static Journal journal(Posting... postings) {
        return journal(JOURNAL_ID, postings);
    }

    private static Posting posting(String glCode, char dc, long amountPaise, String entity) {
        return posting(glCode, dc, amountPaise, entity, "BRL");
    }

    private static Posting posting(String glCode, char dc, long amountPaise, String entity, String currency) {
        return new Posting(glCode, dc, amountPaise, entity, currency, "test", BIZ_DATE);
    }

    private static Posting posting(String glCode, char dc, long amountPaise) {
        return posting(glCode, dc, amountPaise, ENTITY_A);
    }

    private static void assertStage(LedgerState state, String journalId, char expected) {
        assertEquals(Character.valueOf(expected), state.stage(journalId));
    }

    @Test
    void acceptsBalancedJournalAndPersistsAllStages() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B)));

        assertTrue(result.accepted());
        assertEquals("00", result.rc());
        assertEquals("", result.message());
        assertTrue(state.hasJournal(JOURNAL_ID));
        assertStage(state, JOURNAL_ID, 'P');
        assertEquals(2, state.postingsLog().size());
        assertEquals(2, state.postingLogLines().size());

        AccountBalance a = state.balance(ENTITY_A);
        assertNotNull(a);
        assertEquals(10_000L, a.ledgerPaise());
        assertEquals(10_000L, a.availablePaise());
        assertEquals(0L, a.blockedPaise());
        assertEquals("BRL", a.currency());
        assertEquals(BIZ_DATE, a.updated());
        assertEquals(1L, a.sequence());

        AccountBalance b = state.balance(ENTITY_B);
        assertNotNull(b);
        assertEquals(-10_000L, b.ledgerPaise());
        assertEquals(-10_000L, b.availablePaise());
        assertEquals(0L, b.blockedPaise());
        assertEquals(1L, b.sequence());
    }

    @Test
    void rejectsEmptyJournal() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal());

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("INVALID POSTING COUNT", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
        assertTrue(state.stages().isEmpty());
    }

    @Test
    void rejectsMoreThanFiftyPostings() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        List<Posting> postings = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            postings.add(posting("2000", i % 2 == 0 ? 'D' : 'C', 1L, ENTITY_A));
        }

        ValidationResult result = engine.post(new Journal(
                JOURNAL_ID, "T00000000001", "TRANSFER", BIZ_DATE, "TXN", "OP01", "CORR1", "REQ1", postings));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("INVALID POSTING COUNT", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void acceptsExactlyFiftyPostingsAndIncrementsSequencePerPosting() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        List<Posting> postings = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            postings.add(posting("2000", i % 2 == 0 ? 'D' : 'C', 1L, ENTITY_A));
        }

        ValidationResult result = engine.post(new Journal(
                JOURNAL_ID, "T00000000001", "TRANSFER", BIZ_DATE, "TXN", "OP01", "CORR1", "REQ1", postings));

        assertTrue(result.accepted());
        assertEquals(50, state.postingsLog().size());
        AccountBalance balance = state.balance(ENTITY_A);
        assertNotNull(balance);
        assertEquals(0L, balance.ledgerPaise());
        assertEquals(0L, balance.availablePaise());
        assertEquals(50L, balance.sequence());
    }

    @Test
    void rejectsMissingChartOfAccounts() {
        LedgerState state = stateWithAccounts();
        state.setChartOfAccountsPresent(false);
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("1000", 'D', 100L),
                posting("1000", 'C', 100L)));

        assertFalse(result.accepted());
        assertEquals("35", result.rc());
        assertEquals("CHART OF ACCOUNTS MISSING", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void rejectsUnknownGlAccount() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("9999", 'D', 100L),
                posting("1000", 'C', 100L)));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("UNKNOWN GL ACCOUNT", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void rejectsInvalidDebitCreditFlag() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("1000", 'X', 100L),
                posting("1000", 'C', 100L)));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("INVALID DEBIT CREDIT", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void rejectsNonPositiveAmount() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("1000", 'D', 0L),
                posting("1000", 'C', 0L)));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("AMOUNT MUST BE POSITIVE", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void rejectsUnbalancedJournal() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("1000", 'D', 100L),
                posting("1000", 'C', 99L)));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("DEBIT CREDIT MISMATCH", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void lastPostingValidationErrorWins() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult first = engine.validate(journal(
                posting("9999", 'D', 0L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B)));
        assertFalse(first.accepted());
        assertEquals("AMOUNT MUST BE POSITIVE", first.message());

        ValidationResult second = engine.validate(journal(
                posting("1000", 'X', 100L, ENTITY_A),
                posting("9999", 'C', 100L, ENTITY_B)));
        assertFalse(second.accepted());
        assertEquals("UNKNOWN GL ACCOUNT", second.message());
    }

    @Test
    void rejectsNullJournal() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(null);

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("JOURNAL REQUIRED", result.message());
        assertFalse(engine.validate(null).accepted());
        assertEquals("JOURNAL REQUIRED", engine.recover((Journal) null).message());
        assertEquals("JOURNAL REQUIRED", engine.recover((String) null).message());
    }

    @Test
    void rejectsOverflow() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.post(journal(
                posting("1000", 'D', Long.MAX_VALUE),
                posting("1000", 'D', 1L),
                posting("1000", 'C', Long.MAX_VALUE)));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("AMOUNT OVERFLOW", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void rejectsDuplicateJournal() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        Journal journal = journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B));

        assertTrue(engine.post(journal).accepted());

        ValidationResult duplicate = engine.post(journal);

        assertFalse(duplicate.accepted());
        assertEquals("22", duplicate.rc());
        assertEquals("JOURNAL ALREADY WRITTEN", duplicate.message());
        assertEquals(1, state.journals().size());
        assertEquals(2, state.postingsLog().size());
        assertEquals(100L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-100L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(1L, state.balance(ENTITY_A).sequence());
    }

    @Test
    void validationRunsBeforeDuplicateCheck() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        Journal valid = journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B));
        assertTrue(engine.post(valid).accepted());

        ValidationResult result = engine.post(journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 99L, ENTITY_B)));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("DEBIT CREDIT MISMATCH", result.message());
        assertEquals(2, state.postingsLog().size());
    }

    @Test
    void crashAfterJournalPersistsJournalBeforeBalances() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_JOURNAL);
        Journal journal = journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B));

        ValidationResult result = engine.post(journal);

        assertFalse(result.accepted());
        assertEquals("90", result.rc());
        assertEquals("SIMULATED CRASH AFTER JOURNAL", result.message());
        assertTrue(state.hasJournal(JOURNAL_ID));
        assertEquals(journal, state.journal(JOURNAL_ID));
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
        assertStage(state, JOURNAL_ID, 'J');
    }

    @Test
    void crashAfterBalancesUpdatesBalancesBeforePostings() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_BALANCES);
        Journal journal = journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B));

        ValidationResult result = engine.post(journal);

        assertFalse(result.accepted());
        assertEquals("90", result.rc());
        assertEquals("SIMULATED CRASH AFTER BALANCES", result.message());
        assertTrue(state.hasJournal(JOURNAL_ID));
        assertEquals(100L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-100L, state.balance(ENTITY_B).ledgerPaise());
        assertTrue(state.postingsLog().isEmpty());
        assertStage(state, JOURNAL_ID, 'B');
    }

    @Test
    void crashAfterPostingsAppendsPostingsBeforeReturning() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_POSTINGS);
        Journal journal = journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B));

        ValidationResult result = engine.post(journal);

        assertFalse(result.accepted());
        assertEquals("90", result.rc());
        assertEquals("SIMULATED CRASH AFTER POSTINGS", result.message());
        assertTrue(state.hasJournal(JOURNAL_ID));
        assertEquals(100L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-100L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');
    }

    @Test
    void crashPointMapsFromEnvironmentValues() {
        assertEquals(PostingEngine.CrashPoint.NONE, PostingEngine.CrashPoint.fromEnv(null));
        assertEquals(PostingEngine.CrashPoint.NONE, PostingEngine.CrashPoint.fromEnv(""));
        assertEquals(PostingEngine.CrashPoint.NONE, PostingEngine.CrashPoint.fromEnv("   "));
        assertEquals(PostingEngine.CrashPoint.NONE, PostingEngine.CrashPoint.fromEnv("UNKNOWN"));
        assertEquals(PostingEngine.CrashPoint.AFTER_JOURNAL, PostingEngine.CrashPoint.fromEnv("AFTER-JRN"));
        assertEquals(PostingEngine.CrashPoint.AFTER_BALANCES, PostingEngine.CrashPoint.fromEnv("AFTER-BAL"));
        assertEquals(PostingEngine.CrashPoint.AFTER_POSTINGS, PostingEngine.CrashPoint.fromEnv("AFTER-PST"));
        assertEquals("AFTER-JRN", PostingEngine.CrashPoint.AFTER_JOURNAL.envValue());

        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state, "AFTER-BAL");
        ValidationResult result = engine.post(journal(
                posting("1000", 'D', 100L, ENTITY_A),
                posting("1000", 'C', 100L, ENTITY_B)));
        assertEquals("90", result.rc());
        assertEquals("SIMULATED CRASH AFTER BALANCES", result.message());
    }

    @Test
    void assetDebitIncreasesAndCreditDecreases() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B))).accepted());
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-10_000L, state.balance(ENTITY_B).ledgerPaise());

        assertTrue(engine.post(journal(JOURNAL_ID_2,
                posting("1000", 'C', 2_500L, ENTITY_A),
                posting("1000", 'D', 2_500L, ENTITY_B))).accepted());
        assertEquals(7_500L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-7_500L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(2L, state.balance(ENTITY_A).sequence());
        assertEquals(2L, state.balance(ENTITY_B).sequence());
    }

    @Test
    void liabilityDebitDecreasesAndCreditIncreases() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("2000", 'D', 10_000L, ENTITY_A),
                posting("2000", 'C', 10_000L, ENTITY_B))).accepted());
        assertEquals(-10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(10_000L, state.balance(ENTITY_B).ledgerPaise());

        assertTrue(engine.post(journal(JOURNAL_ID_2,
                posting("2000", 'C', 2_500L, ENTITY_A),
                posting("2000", 'D', 2_500L, ENTITY_B))).accepted());
        assertEquals(-7_500L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(7_500L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(2L, state.balance(ENTITY_A).sequence());
        assertEquals(2L, state.balance(ENTITY_B).sequence());
    }

    @Test
    void otherGlTypesLeaveDeltaUnchanged() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("3000", 'D', 5_000L, ENTITY_A),
                posting("3000", 'C', 5_000L, ENTITY_B))).accepted());
        assertEquals(5_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(5_000L, state.balance(ENTITY_B).ledgerPaise());

        assertTrue(engine.post(journal(JOURNAL_ID_2,
                posting("4000", 'D', 2_000L, ENTITY_A),
                posting("4000", 'C', 2_000L, ENTITY_B))).accepted());
        assertEquals(7_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(7_000L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(2L, state.balance(ENTITY_A).sequence());
        assertEquals(2L, state.balance(ENTITY_B).sequence());
    }

    @Test
    void availableEqualsLedgerMinusBlockedAndPreservesBlocked() {
        LedgerState state = stateWithAccounts();
        state.putBalance(new AccountBalance(
                ENTITY_A, 50_000L, 30_000L, 20_000L, "BRL", "20261001", 5L));
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("2000", 'C', 10_000L, ENTITY_A),
                posting("2000", 'D', 10_000L, ENTITY_B))).accepted());

        AccountBalance a = state.balance(ENTITY_A);
        assertEquals(60_000L, a.ledgerPaise());
        assertEquals(20_000L, a.blockedPaise());
        assertEquals(40_000L, a.availablePaise());
        assertEquals(a.ledgerPaise() - a.blockedPaise(), a.availablePaise());
        assertEquals("BRL", a.currency());
        assertEquals(BIZ_DATE, a.updated());
        assertEquals(6L, a.sequence());

        AccountBalance b = state.balance(ENTITY_B);
        assertEquals(-10_000L, b.ledgerPaise());
        assertEquals(0L, b.blockedPaise());
        assertEquals(-10_000L, b.availablePaise());
        assertEquals(1L, b.sequence());
    }

    @Test
    void newBalanceUsesPostingCurrencyAndExistingPreservesCurrency() {
        LedgerState state = stateWithAccounts();
        state.putBalance(new AccountBalance(
                ENTITY_A, 0L, 0L, 0L, "USD", "20261001", 0L));
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("1000", 'D', 1_000L, ENTITY_A, "BRL"),
                posting("1000", 'C', 1_000L, ENTITY_B, "EUR"))).accepted());

        AccountBalance a = state.balance(ENTITY_A);
        assertEquals("USD", a.currency());
        assertEquals(1_000L, a.ledgerPaise());
        assertEquals(BIZ_DATE, a.updated());
        assertEquals(1L, a.sequence());

        AccountBalance b = state.balance(ENTITY_B);
        assertEquals("EUR", b.currency());
        assertEquals(-1_000L, b.ledgerPaise());
        assertEquals(BIZ_DATE, b.updated());
        assertEquals(1L, b.sequence());
    }

    @Test
    void sequenceIncrementsOncePerPostingForSameEntity() {
        LedgerState state = stateWithAccounts();
        state.putBalance(new AccountBalance(
                ENTITY_A, 0L, 0L, 0L, "BRL", "20261001", 5L));
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("2000", 'D', 1_000L, ENTITY_A),
                posting("2000", 'C', 1_000L, ENTITY_A))).accepted());

        AccountBalance a = state.balance(ENTITY_A);
        assertEquals(0L, a.ledgerPaise());
        assertEquals(0L, a.availablePaise());
        assertEquals(7L, a.sequence());
        assertEquals(2, state.postingsLog().size());
    }

    @Test
    void skipsBlankEntity() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("2000", 'D', 1_000L, ""),
                posting("2000", 'C', 1_000L, "   "),
                posting("2000", 'C', 1_000L, null),
                posting("2000", 'D', 1_000L, ENTITY_A))).accepted());

        assertEquals(1, state.balances().size());
        AccountBalance a = state.balance(ENTITY_A);
        assertEquals(-1_000L, a.ledgerPaise());
        assertEquals(1L, a.sequence());
        assertEquals(4, state.postingsLog().size());
        assertEquals("GLP|2000|D|10.00||BRL|J00000000001|20261002", state.postingLogLines().get(0));
        assertEquals("GLP|2000|C|10.00||BRL|J00000000001|20261002", state.postingLogLines().get(1));
        assertEquals("GLP|2000|C|10.00||BRL|J00000000001|20261002", state.postingLogLines().get(2));
        assertEquals("GLP|2000|D|10.00|A00000000001|BRL|J00000000001|20261002",
                state.postingLogLines().get(3));
    }

    @Test
    void skipsMissingGlDuringRecoveryBalanceUpdate() {
        LedgerState state = stateWithAccounts();
        state.putBalance(new AccountBalance(
                ENTITY_A, 500L, 500L, 0L, "BRL", "20261001", 5L));
        PostingEngine crashing = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_JOURNAL);
        Journal journal = journal(
                posting("2000", 'D', 1_000L, ENTITY_A),
                posting("1000", 'C', 1_000L, ENTITY_B));

        ValidationResult crash = crashing.post(journal);
        assertEquals("90", crash.rc());
        assertStage(state, JOURNAL_ID, 'J');

        state.removeGlAccount("2000");
        PostingEngine recovering = new PostingEngine(state);
        ValidationResult recovered = recovering.recover(JOURNAL_ID);

        assertTrue(recovered.accepted());
        AccountBalance a = state.balance(ENTITY_A);
        assertEquals(500L, a.ledgerPaise());
        assertEquals(5L, a.sequence());
        AccountBalance b = state.balance(ENTITY_B);
        assertEquals(-1_000L, b.ledgerPaise());
        assertEquals(1L, b.sequence());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');
    }

    @Test
    void postingsLogFormatMatchesGlpContract() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        assertTrue(engine.post(journal(
                posting("2000", 'D', 10_000L, ENTITY_A, "BRL"),
                posting("1000", 'C', 10_000L, ENTITY_B, "BRL"),
                posting("2000", 'D', 5L, ENTITY_A, "USD"),
                posting("1000", 'C', 5L, ENTITY_B, "USD"))).accepted());

        assertEquals(List.of(
                "GLP|2000|D|100.00|A00000000001|BRL|J00000000001|20261002",
                "GLP|1000|C|100.00|A00000000002|BRL|J00000000001|20261002",
                "GLP|2000|D|0.05|A00000000001|USD|J00000000001|20261002",
                "GLP|1000|C|0.05|A00000000002|USD|J00000000001|20261002"),
                state.postingLogLines());
    }

    @Test
    void postingLogEntryTrimsFieldsAndFormatsAmounts() {
        PostingLogEntry entry = new PostingLogEntry(
                " 2000 ", 'D', 10_000L, " A1 ", " BRL ", " J1 ", " 20261002 ");

        assertEquals("GLP|2000|D|100.00|A1|BRL|J1|20261002", entry.toLogLine());
        assertEquals("0.00", PostingLogEntry.formatAmount(0L));
        assertEquals("0.05", PostingLogEntry.formatAmount(5L));
        assertEquals("1.00", PostingLogEntry.formatAmount(100L));
        assertEquals("1234.56", PostingLogEntry.formatAmount(123_456L));
        assertEquals("-0.05", PostingLogEntry.formatAmount(-5L));
        assertEquals("-1234.56", PostingLogEntry.formatAmount(-123_456L));
    }

    @Test
    void recoverAfterJournalCrashCompletesPosting() {
        LedgerState state = stateWithAccounts();
        PostingEngine crashing = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_JOURNAL);
        PostingEngine recovering = new PostingEngine(state);
        Journal journal = journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B));

        assertEquals("90", crashing.post(journal).rc());
        assertStage(state, JOURNAL_ID, 'J');
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());

        ValidationResult recovered = recovering.recover(journal);

        assertTrue(recovered.accepted());
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-10_000L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(1L, state.balance(ENTITY_A).sequence());
        assertEquals(1L, state.balance(ENTITY_B).sequence());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');

        ValidationResult again = recovering.recover(JOURNAL_ID);
        assertTrue(again.accepted());
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(1L, state.balance(ENTITY_A).sequence());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');
    }

    @Test
    void recoverAfterBalancesCrashDoesNotDoubleUpdateBalances() {
        LedgerState state = stateWithAccounts();
        PostingEngine crashing = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_BALANCES);
        PostingEngine recovering = new PostingEngine(state);
        Journal journal = journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B));

        assertEquals("90", crashing.post(journal).rc());
        assertStage(state, JOURNAL_ID, 'B');
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-10_000L, state.balance(ENTITY_B).ledgerPaise());
        assertTrue(state.postingsLog().isEmpty());

        ValidationResult recovered = recovering.recover(JOURNAL_ID);

        assertTrue(recovered.accepted());
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-10_000L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(1L, state.balance(ENTITY_A).sequence());
        assertEquals(1L, state.balance(ENTITY_B).sequence());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');

        assertTrue(recovering.recover(JOURNAL_ID).accepted());
        assertEquals(1L, state.balance(ENTITY_A).sequence());
        assertEquals(2, state.postingsLog().size());
    }

    @Test
    void recoverAfterPostingsCrashIsNoOp() {
        LedgerState state = stateWithAccounts();
        PostingEngine crashing = new PostingEngine(state, PostingEngine.CrashPoint.AFTER_POSTINGS);
        PostingEngine recovering = new PostingEngine(state);
        Journal journal = journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B));

        assertEquals("90", crashing.post(journal).rc());
        assertStage(state, JOURNAL_ID, 'P');
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(2, state.postingsLog().size());

        ValidationResult recovered = recovering.recover(JOURNAL_ID);

        assertTrue(recovered.accepted());
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(1L, state.balance(ENTITY_A).sequence());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');
    }

    @Test
    void recoverWithBlankStageReplaysBalancesAndLog() {
        LedgerState state = stateWithAccounts();
        Journal journal = journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B));
        state.appendJournal(journal);
        assertNull(state.stage(JOURNAL_ID));
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.recover(JOURNAL_ID);

        assertTrue(result.accepted());
        assertEquals(10_000L, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-10_000L, state.balance(ENTITY_B).ledgerPaise());
        assertEquals(2, state.postingsLog().size());
        assertStage(state, JOURNAL_ID, 'P');
    }

    @Test
    void recoverUnknownJournalIsRejected() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.recover("UNKNOWN");

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("NO DURABLE EFFECT SAFE TO RETRY", result.message());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
    }

    @Test
    void recoverAppendsOnlyMissingPostings() {
        LedgerState state = stateWithAccounts();
        Journal journal = journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B));
        state.appendJournal(journal);
        state.markStage(JOURNAL_ID, 'B');
        state.appendPosting(PostingLogEntry.fromPosting(journal.postings().get(0), journal));
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.recover(JOURNAL_ID);

        assertTrue(result.accepted());
        assertEquals(2, state.postingsLog().size());
        assertEquals(List.of(
                "GLP|1000|D|100.00|A00000000001|BRL|J00000000001|20261002",
                "GLP|1000|C|100.00|A00000000002|BRL|J00000000001|20261002"),
                state.postingLogLines());
        assertTrue(state.balances().isEmpty());
        assertStage(state, JOURNAL_ID, 'P');
    }

    @Test
    void recoverStageBWithCompletePostingsMarksPWithoutDuplicates() {
        LedgerState state = stateWithAccounts();
        Journal journal = journal(
                posting("1000", 'D', 10_000L, ENTITY_A),
                posting("1000", 'C', 10_000L, ENTITY_B));
        state.appendJournal(journal);
        state.markStage(JOURNAL_ID, 'B');
        for (Posting posting : journal.postings()) {
            state.appendPosting(PostingLogEntry.fromPosting(posting, journal));
        }
        PostingEngine engine = new PostingEngine(state);

        ValidationResult result = engine.recover(JOURNAL_ID);

        assertTrue(result.accepted());
        assertEquals(2, state.postingsLog().size());
        assertTrue(state.balances().isEmpty());
        assertStage(state, JOURNAL_ID, 'P');
    }
}
