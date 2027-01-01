package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuthorizationGuardTest {

    private static final String BIZ_DATE = "20261002";
    private static final String ENTITY_A = "A00000000001";
    private static final String ENTITY_B = "A00000000002";

    private final List<AuditRecord> audits = new ArrayList<>();
    private final List<EventRecord> events = new ArrayList<>();

    private static LedgerState stateWithAccounts() {
        LedgerState state = new LedgerState();
        state.addGlAccount(new GlAccount("1000", "Cash", 'A', 'A'));
        state.addGlAccount(new GlAccount("2000", "Customer Deposits", 'L', 'A'));
        return state;
    }

    private PostingEngine engine(LedgerState state) {
        return new PostingEngine(state, audits::add, events::add);
    }

    private static Journal journal(String journalId, String operator, String role) {
        return new Journal(
                journalId,
                "T00000000001",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                operator,
                "CORR1",
                "REQ1",
                List.of(
                        new Posting("1000", 'D', 10_000L, ENTITY_A, "BRL", "test", BIZ_DATE),
                        new Posting("1000", 'C', 10_000L, ENTITY_B, "BRL", "test", BIZ_DATE)),
                role);
    }

    private static void assertNoStateOrSinkMutation(
            LedgerState state, List<AuditRecord> audits, List<EventRecord> events) {
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
        assertTrue(state.stages().isEmpty());
        assertTrue(audits.isEmpty());
        assertTrue(events.isEmpty());
    }

    @Test
    void missingOperatorIsRejectedWithRc20AndNoStateOrSinkMutation() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);

        ValidationResult result = engine.post(journal("J1", null, "TELLER"));

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("OPERATOR REQUIRED", result.message());
        assertNoStateOrSinkMutation(state, audits, events);
    }

    @Test
    void blankOperatorIsRejectedWithRc20AndNoStateOrSinkMutation() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);

        ValidationResult empty = engine.post(journal("J1", "", "TELLER"));
        ValidationResult spaces = engine.post(journal("J2", "   ", "TELLER"));

        assertFalse(empty.accepted());
        assertEquals("20", empty.rc());
        assertEquals("OPERATOR REQUIRED", empty.message());
        assertFalse(spaces.accepted());
        assertEquals("20", spaces.rc());
        assertEquals("OPERATOR REQUIRED", spaces.message());
        assertNoStateOrSinkMutation(state, audits, events);
    }

    @Test
    void disallowedRoleIsRejectedWithRc20AndNoStateOrSinkMutation() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);

        ValidationResult guest = engine.post(journal("J1", "OP01", "GUEST"));
        ValidationResult intern = engine.post(journal("J2", "OP01", "INTERN"));
        ValidationResult nullRole = engine.post(journal("J3", "OP01", null));

        assertFalse(guest.accepted());
        assertEquals("20", guest.rc());
        assertEquals("OPERATOR ROLE NOT ALLOWED", guest.message());
        assertFalse(intern.accepted());
        assertEquals("20", intern.rc());
        assertEquals("OPERATOR ROLE NOT ALLOWED", intern.message());
        assertFalse(nullRole.accepted());
        assertEquals("20", nullRole.rc());
        assertEquals("OPERATOR ROLE NOT ALLOWED", nullRole.message());
        assertNoStateOrSinkMutation(state, audits, events);
    }

    @Test
    void acceptedJournalIncludesOperatorInAuditAndEmitsOneEvent() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);

        ValidationResult result = engine.post(journal("J1", "TEL42", "TELLER"));

        assertTrue(result.accepted());
        assertEquals("00", result.rc());
        assertTrue(state.hasJournal("J1"));
        assertEquals(2, state.postingsLog().size());
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
        AuditRecord audit = audits.get(0);
        assertNotNull(audit.operator());
        assertEquals("TEL42", audit.operator());
        assertEquals("TXN.POST", audit.action());
        assertEquals("T00000000001", audit.entity());
        assertEquals("CORR1", audit.corr());
        assertEquals("POSTED", audit.after());
        assertEquals("00", audit.result());
        assertEquals("T00000000001", events.get(0).key());
    }

    @Test
    void defaultRoleIsAllowedForLegacyJournalRecordsAndAuditCarriesOperator() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        Journal legacy = new Journal(
                "J1",
                "T00000000001",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR1",
                "REQ1",
                List.of(
                        new Posting("1000", 'D', 10_000L, ENTITY_A, "BRL", "test", BIZ_DATE),
                        new Posting("1000", 'C', 10_000L, ENTITY_B, "BRL", "test", BIZ_DATE)));

        ValidationResult result = engine.post(legacy);

        assertTrue(result.accepted());
        assertEquals(AuthorizationGuard.DEFAULT_ROLE, legacy.role());
        assertTrue(AuthorizationGuard.ALLOWED_ROLES.contains(legacy.role()));
        assertEquals(1, audits.size());
        assertEquals("OP01", audits.get(0).operator());
        assertEquals(1, events.size());
    }

    @Test
    void authorizationRunsBeforeDuplicateCheckAndValidation() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        assertTrue(engine.post(journal("J1", "OP01", "TELLER")).accepted());

        List<AuditRecord> savedAudits = new ArrayList<>(audits);
        List<EventRecord> savedEvents = new ArrayList<>(events);

        ValidationResult duplicate = engine.post(journal("J1", null, "TELLER"));
        assertEquals("20", duplicate.rc());
        assertEquals("OPERATOR REQUIRED", duplicate.message());

        ValidationResult unbalancedUnauthorized = engine.post(new Journal(
                "J2",
                "T00000000002",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR2",
                "REQ2",
                List.of(
                        new Posting("1000", 'D', 10_000L, ENTITY_A, "BRL", "test", BIZ_DATE),
                        new Posting("1000", 'C', 9_000L, ENTITY_B, "BRL", "test", BIZ_DATE)),
                "GUEST"));
        assertEquals("20", unbalancedUnauthorized.rc());
        assertEquals("OPERATOR ROLE NOT ALLOWED", unbalancedUnauthorized.message());

        assertEquals(1, state.journals().size());
        assertEquals(2, state.postingsLog().size());
        assertEquals(savedAudits, audits);
        assertEquals(savedEvents, events);
    }

    @Test
    void mapperCarriesRequestRoleToPostingBoundary() {
        TransactionPostingRequest request = new TransactionPostingRequest(
                "T00000000001",
                "DEPOSIT",
                "PO",
                "",
                ENTITY_A,
                10_000L,
                "BRL",
                "test",
                "OP01",
                "CORR1",
                "REQ1",
                "",
                "",
                BIZ_DATE,
                "J1",
                "",
                "",
                0L,
                0L,
                0L,
                0,
                List.of(),
                BIZ_DATE,
                1,
                "GUEST");
        TransactionPostingResult mapped = new TransactionPostingMapper().map(request);
        assertTrue(mapped.accepted());
        assertEquals("GUEST", mapped.journal().role());

        LedgerState state = stateWithAccounts();
        PostingEngine engine = engine(state);
        ValidationResult result = engine.post(mapped.journal());
        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("OPERATOR ROLE NOT ALLOWED", result.message());
        assertNoStateOrSinkMutation(state, audits, events);
    }
}
