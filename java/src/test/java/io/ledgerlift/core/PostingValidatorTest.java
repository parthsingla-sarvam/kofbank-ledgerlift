package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PostingValidatorTest {

    private static final Set<String> GL = Set.of("1000", "2000", "3000", "4000");

    private final PostingValidator validator = new PostingValidator();

    @Test
    void acceptsBalancedJournal() {
        Journal journal = journal(
                posting("2000", 'D', 10_000L),
                posting("2000", 'C', 10_000L));

        ValidationResult result = validator.validate(journal, GL);

        assertTrue(result.accepted());
        assertEquals("00", result.rc());
    }

    @Test
    void rejectsEmptyJournal() {
        ValidationResult result = validator.validate(journal(), GL);

        assertFalse(result.accepted());
        assertEquals("INVALID POSTING COUNT", result.message());
    }

    @Test
    void rejectsMoreThanFiftyPostings() {
        List<Posting> postings = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            postings.add(posting("2000", i % 2 == 0 ? 'D' : 'C', 1L));
        }

        ValidationResult result = validator.validate(journal(postings), GL);

        assertFalse(result.accepted());
        assertEquals("INVALID POSTING COUNT", result.message());
    }

    @Test
    void acceptsExactlyFiftyBalancedPostings() {
        List<Posting> postings = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            postings.add(posting("2000", i % 2 == 0 ? 'D' : 'C', 1L));
        }

        ValidationResult result = validator.validate(journal(postings), GL);

        assertTrue(result.accepted());
    }

    @Test
    void rejectsUnknownGlAccount() {
        ValidationResult result = validator.validate(
                journal(posting("9999", 'D', 1L), posting("2000", 'C', 1L)), GL);

        assertFalse(result.accepted());
        assertEquals("UNKNOWN GL ACCOUNT", result.message());
    }

    @Test
    void rejectsInvalidDebitCreditFlag() {
        ValidationResult result = validator.validate(
                journal(posting("2000", 'X', 1L), posting("2000", 'C', 1L)), GL);

        assertFalse(result.accepted());
        assertEquals("INVALID DEBIT CREDIT", result.message());
    }

    @Test
    void rejectsNonPositiveAmount() {
        ValidationResult result = validator.validate(
                journal(posting("2000", 'D', 0L), posting("2000", 'C', 0L)), GL);

        assertFalse(result.accepted());
        assertEquals("AMOUNT MUST BE POSITIVE", result.message());
    }

    @Test
    void rejectsUnbalancedJournal() {
        ValidationResult result = validator.validate(
                journal(posting("2000", 'D', 100L), posting("2000", 'C', 99L)), GL);

        assertFalse(result.accepted());
        assertEquals("DEBIT CREDIT MISMATCH", result.message());
    }

    @Test
    void rejectsOverflow() {
        ValidationResult result = validator.validate(
                journal(
                        posting("2000", 'D', Long.MAX_VALUE),
                        posting("2000", 'D', 1L),
                        posting("2000", 'C', Long.MAX_VALUE)),
                GL);

        assertFalse(result.accepted());
        assertEquals("AMOUNT OVERFLOW", result.message());
    }

    private static Journal journal(Posting... postings) {
        return journal(List.of(postings));
    }

    private static Journal journal(List<Posting> postings) {
        return new Journal(
                "J00000000001",
                "T00000000001",
                "TRANSFER",
                "20261002",
                "TXN",
                "OP01",
                "CORR1",
                "REQ1",
                postings);
    }

    private static Posting posting(String glCode, char dc, long amountPaise) {
        return new Posting(glCode, dc, amountPaise, "A00000000001", "BRL", "test", "20261002");
    }
}
