package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InputSafetyTest {

    static final long MAX_AMOUNT_PAISE = 99_999_999_999_999_999L;

    private static final String BIZ_DATE = "20261002";
    private static final Set<String> GL = Set.of("1000", "2000");
    private static final String ENTITY_A = "A00000000001";
    private static final String ENTITY_B = "A00000000002";

    private final PostingValidator validator = new PostingValidator();

    private static LedgerState stateWithAccounts() {
        LedgerState state = new LedgerState();
        state.addGlAccount(new GlAccount("1000", "Cash", 'A', 'A'));
        state.addGlAccount(new GlAccount("2000", "Customer Deposits", 'L', 'A'));
        return state;
    }

    private static Journal journal(long amountPaise) {
        return new Journal(
                "J1",
                "T00000000001",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR1",
                "REQ1",
                List.of(
                        new Posting("1000", 'D', amountPaise, ENTITY_A, "BRL", "test", BIZ_DATE),
                        new Posting("1000", 'C', amountPaise, ENTITY_B, "BRL", "test", BIZ_DATE)));
    }

    private static void assertStateUnchanged(LedgerState state) {
        assertTrue(state.journals().isEmpty());
        assertTrue(state.balances().isEmpty());
        assertTrue(state.postingsLog().isEmpty());
        assertTrue(state.stages().isEmpty());
    }

    @Test
    void boundMatchesPicS9Of15V99MaximumInPaise() {
        assertEquals(999_999_999_999_999_99L, MAX_AMOUNT_PAISE);
        assertEquals(MAX_AMOUNT_PAISE, PostingValidator.MAX_AMOUNT_PAISE);
        assertEquals(MAX_AMOUNT_PAISE, PostingEngine.MAX_AMOUNT_PAISE);
        assertEquals(MAX_AMOUNT_PAISE, PostingRules.MAX_AMOUNT_PAISE);
        assertEquals("999999999999999.99", PostingLogEntry.formatAmount(MAX_AMOUNT_PAISE));
    }

    @Test
    void exactMaximumIsAcceptedAtValidationAndPosting() {
        ValidationResult validated = validator.validate(journal(MAX_AMOUNT_PAISE), GL);
        assertTrue(validated.accepted());
        assertEquals("00", validated.rc());

        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        ValidationResult result = engine.post(journal(MAX_AMOUNT_PAISE));

        assertTrue(result.accepted());
        assertEquals("00", result.rc());
        assertTrue(state.hasJournal("J1"));
        assertEquals(2, state.postingsLog().size());
        assertEquals(MAX_AMOUNT_PAISE, state.balance(ENTITY_A).ledgerPaise());
        assertEquals(-MAX_AMOUNT_PAISE, state.balance(ENTITY_B).ledgerPaise());
        assertEquals("GLP|1000|D|999999999999999.99|A00000000001|BRL|J1|20261002",
                state.postingLogLines().get(0));
    }

    @Test
    void maximumPlusOneIsRejectedWithRc20AndNoStateChange() {
        long tooLarge = MAX_AMOUNT_PAISE + 1L;

        ValidationResult validated = validator.validate(journal(tooLarge), GL);
        assertFalse(validated.accepted());
        assertEquals("20", validated.rc());
        assertEquals("AMOUNT EXCEEDS MAXIMUM", validated.message());

        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        ValidationResult engineValidated = engine.validate(journal(tooLarge));
        assertFalse(engineValidated.accepted());
        assertEquals("20", engineValidated.rc());
        assertEquals("AMOUNT EXCEEDS MAXIMUM", engineValidated.message());

        ValidationResult posted = engine.post(journal(tooLarge));
        assertFalse(posted.accepted());
        assertEquals("20", posted.rc());
        assertEquals("AMOUNT EXCEEDS MAXIMUM", posted.message());
        assertStateUnchanged(state);
    }

    @Test
    void longMaxValueIsRejectedWithoutStateChange() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);
        Journal huge = new Journal(
                "J1",
                "T00000000001",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR1",
                "REQ1",
                List.of(
                        new Posting("1000", 'D', Long.MAX_VALUE, ENTITY_A, "BRL", "test", BIZ_DATE),
                        new Posting("1000", 'C', Long.MAX_VALUE, ENTITY_B, "BRL", "test", BIZ_DATE)));

        ValidationResult validated = validator.validate(huge, GL);
        assertFalse(validated.accepted());
        assertEquals("20", validated.rc());
        assertEquals("AMOUNT EXCEEDS MAXIMUM", validated.message());

        ValidationResult posted = engine.post(huge);
        assertFalse(posted.accepted());
        assertEquals("20", posted.rc());
        assertEquals("AMOUNT EXCEEDS MAXIMUM", posted.message());
        assertStateUnchanged(state);
    }

    @Test
    void negativeAndNullGuardsAreRejectedWithRc20AndNoStateChange() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult nullJournal = engine.post(null);
        assertFalse(nullJournal.accepted());
        assertEquals("20", nullJournal.rc());
        assertEquals("JOURNAL REQUIRED", nullJournal.message());

        ValidationResult nullChart = validator.validate(journal(100L), null);
        assertFalse(nullChart.accepted());
        assertEquals("20", nullChart.rc());
        assertEquals("CHART OF ACCOUNTS REQUIRED", nullChart.message());

        Journal nullPosting = new Journal(
                "J2",
                "T00000000002",
                "TRANSFER",
                BIZ_DATE,
                "TXN",
                "OP01",
                "CORR2",
                "REQ2",
                java.util.Arrays.asList(
                        new Posting("1000", 'D', 100L, ENTITY_A, "BRL", "test", BIZ_DATE),
                        null));
        ValidationResult postingResult = validator.validate(nullPosting, GL);
        assertFalse(postingResult.accepted());
        assertEquals("20", postingResult.rc());
        assertEquals("POSTING REQUIRED", postingResult.message());

        ValidationResult enginePostingResult = engine.post(nullPosting);
        assertFalse(enginePostingResult.accepted());
        assertEquals("20", enginePostingResult.rc());
        assertEquals("POSTING REQUIRED", enginePostingResult.message());
        assertStateUnchanged(state);
    }

    @Test
    void negativeAmountIsRejectedWithRc20AndNoStateChange() {
        LedgerState state = stateWithAccounts();
        PostingEngine engine = new PostingEngine(state);

        ValidationResult validated = validator.validate(journal(-100L), GL);
        assertFalse(validated.accepted());
        assertEquals("20", validated.rc());
        assertEquals("AMOUNT MUST BE POSITIVE", validated.message());

        ValidationResult posted = engine.post(journal(-100L));
        assertFalse(posted.accepted());
        assertEquals("20", posted.rc());
        assertEquals("AMOUNT MUST BE POSITIVE", posted.message());
        assertStateUnchanged(state);
    }
}
