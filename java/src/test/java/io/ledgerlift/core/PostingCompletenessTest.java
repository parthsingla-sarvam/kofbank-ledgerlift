package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * C6 integration test: accepted journals write one postings-log line per
 * posting and exactly one audit record and one event record; rejected or
 * unauthorized journals write none.
 */
class PostingCompletenessTest {

    private static final String BIZ_DATE = "20261002";

    private final List<AuditRecord> audits = new ArrayList<>();
    private final List<EventRecord> events = new ArrayList<>();

    private static LedgerState stateWithAccounts() {
        LedgerState state = new LedgerState();
        state.addGlAccount(new GlAccount("1000", "Cash", 'A', 'A'));
        state.addGlAccount(new GlAccount("2000", "Customer Deposits", 'L', 'A'));
        state.addGlAccount(new GlAccount("4000", "Revenue", 'R', 'A'));
        return state;
    }

    private PostingEngine engine(LedgerState state) {
        return new PostingEngine(state, audits::add, events::add);
    }

    private static Journal multiPostingJournal(String journalId, String txnId) {
        return new Journal(
                journalId,
                txnId,
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR-" + journalId,
                "REQ-" + journalId,
                List.of(
                        new Posting("1000", 'D', 10_000L, "A1", "BRL", "cash", BIZ_DATE),
                        new Posting("1000", 'D', 5_000L, "A2", "BRL", "cash", BIZ_DATE),
                        new Posting("2000", 'C', 12_000L, "A3", "BRL", "deposit", BIZ_DATE),
                        new Posting("4000", 'C', 3_000L, "A4", "BRL", "fee", BIZ_DATE)));
    }

    private static Journal unbalancedJournal(String journalId, String txnId) {
        return new Journal(
                journalId,
                txnId,
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR-" + journalId,
                "REQ-" + journalId,
                List.of(
                        new Posting("1000", 'D', 10_000L, "A1", "BRL", "cash", BIZ_DATE),
                        new Posting("1000", 'C', 9_999L, "A2", "BRL", "cash", BIZ_DATE)));
    }

    @Test
    void acceptedMultiPostingJournalWritesExactPostingsAndSingleAuditEvent() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        Journal journal = multiPostingJournal("J0001", "T0001");

        ValidationResult result = engine.post(journal);

        assertTrue(result.accepted());
        assertEquals("00", result.rc());
        assertEquals(1, state.journals().size());
        assertEquals(4, state.postingsLog().size());
        assertEquals(4, state.postingLogLines().size());
        assertEquals(4L, state.countPostingsForJournal("J0001"));
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
        assertEquals("OP01", audits.get(0).operator());
        assertEquals("TXN.POST", audits.get(0).action());
        assertEquals("T0001", audits.get(0).entity());
        assertEquals("CORR-J0001", audits.get(0).corr());
        assertEquals("T0001", events.get(0).key());
        assertEquals("TRANSACTION.POSTED.v1", events.get(0).type());
        assertTrue(state.hasJournal("J0001"));
        assertEquals(Character.valueOf('P'), state.stage("J0001"));
    }

    @Test
    void eachAcceptedJournalAddsOneAuditAndOneEventAndOneLinePerPosting() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);

        assertTrue(engine.post(multiPostingJournal("J0001", "T0001")).accepted());
        assertTrue(engine.post(multiPostingJournal("J0002", "T0002")).accepted());

        assertEquals(2, state.journals().size());
        assertEquals(8, state.postingsLog().size());
        assertEquals(4L, state.countPostingsForJournal("J0001"));
        assertEquals(4L, state.countPostingsForJournal("J0002"));
        assertEquals(2, audits.size());
        assertEquals(2, events.size());
        assertEquals("T0001", audits.get(0).entity());
        assertEquals("T0002", audits.get(1).entity());
    }

    @Test
    void rejectedJournalWritesNoPostingsNoAuditAndNoEvent() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);

        ValidationResult result = engine.post(unbalancedJournal("J0001", "T0001"));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("DEBIT CREDIT MISMATCH", result.message());
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
        assertTrue(state.stages().isEmpty());
        assertTrue(audits.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void unauthorizedJournalWritesNoPostingsNoAuditAndNoEvent() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        Journal missingOperator = new Journal(
                "J0001",
                "T0001",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                " ",
                "CORR1",
                "REQ1",
                List.of(
                        new Posting("1000", 'D', 10_000L, "A1", "BRL", "cash", BIZ_DATE),
                        new Posting("1000", 'C', 10_000L, "A2", "BRL", "cash", BIZ_DATE)));
        Journal disallowedRole = new Journal(
                "J0002",
                "T0002",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR2",
                "REQ2",
                List.of(
                        new Posting("1000", 'D', 10_000L, "A1", "BRL", "cash", BIZ_DATE),
                        new Posting("1000", 'C', 10_000L, "A2", "BRL", "cash", BIZ_DATE)),
                "GUEST");

        assertEquals("20", engine.post(missingOperator).rc());
        assertEquals("20", engine.post(disallowedRole).rc());

        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
        assertTrue(state.stages().isEmpty());
        assertTrue(audits.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void duplicateJournalDoesNotAddSecondPostingsAuditOrEvent() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        Journal journal = multiPostingJournal("J0001", "T0001");

        assertTrue(engine.post(journal).accepted());
        List<String> linesAfterFirst = state.postingLogLines();
        ValidationResult duplicate = engine.post(journal);

        assertFalse(duplicate.accepted());
        assertEquals("22", duplicate.rc());
        assertEquals("JOURNAL ALREADY WRITTEN", duplicate.message());
        assertEquals(linesAfterFirst, state.postingLogLines());
        assertEquals(4, state.postingsLog().size());
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
    }

    @Test
    void crashAfterJournalWritesNoPostingsAuditOrEvent() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(
                state, PostingEngine.CrashPoint.AFTER_JOURNAL, audits::add, events::add);

        ValidationResult result = engine.post(multiPostingJournal("J0001", "T0001"));

        assertFalse(result.accepted());
        assertEquals("90", result.rc());
        assertTrue(state.hasJournal("J0001"));
        assertTrue(state.postingsLog().isEmpty());
        assertTrue(audits.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void noPostingLogLineExistsWithoutPersistedJournal() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        assertTrue(engine.post(multiPostingJournal("J0001", "T0001")).accepted());

        for (PostingLogEntry entry : state.postingsLog()) {
            assertTrue(state.hasJournal(entry.journalId()));
        }
    }
}
