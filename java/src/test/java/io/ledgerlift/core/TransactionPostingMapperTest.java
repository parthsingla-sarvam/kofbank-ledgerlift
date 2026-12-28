package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TransactionPostingMapperTest {

    private static final Set<String> GL = TransactionPostingMapper.SUPPORTED_GL_CODES;
    private static final String TXN_ID = "T00000000001";
    private static final String JRN_ID = "J00000000001";
    private static final String SRC = "A00000000001";
    private static final String DST = "A00000000002";
    private static final String FACILITY = "F00000000001";
    private static final String CURRENCY = "BRL";
    private static final String DESCR = "test";
    private static final String BIZ_DATE = "20261002";
    private static final String OPERATOR = "OP01";
    private static final String CORR = "CORR1";
    private static final String REQUEST = "REQ1";
    private static final long AMOUNT = 10_000L;

    private final TransactionPostingMapper mapper = new TransactionPostingMapper();
    private final PostingValidator validator = new PostingValidator();

    @Test
    void mapsDepositNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("DEPOSIT", "ST"));
        assertJournalHeader(normal.journal(), "DEPOSIT");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "1000", 'D', AMOUNT, "");
        assertPosting(normal.journal().postings().get(1), "2000", 'C', AMOUNT, DST);

        TransactionPostingResult reversal = mapValid(request("DEPOSIT", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "2000", 'D', AMOUNT, DST);
        assertPosting(reversal.journal().postings().get(1), "1000", 'C', AMOUNT, "");
    }

    @Test
    void mapsWithdrawNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("WITHDRAW", "ST"));
        assertJournalHeader(normal.journal(), "WITHDRAW");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "1000", 'C', AMOUNT, "");

        TransactionPostingResult reversal = mapValid(request("WITHDRAW", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "1000", 'D', AMOUNT, "");
        assertPosting(reversal.journal().postings().get(1), "2000", 'C', AMOUNT, SRC);
    }

    @Test
    void mapsTransferNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("TRANSFER", "ST"));
        assertJournalHeader(normal.journal(), "TRANSFER");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "2000", 'C', AMOUNT, DST);

        TransactionPostingResult reversal = mapValid(request("TRANSFER", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "2000", 'D', AMOUNT, DST);
        assertPosting(reversal.journal().postings().get(1), "2000", 'C', AMOUNT, SRC);
    }

    @Test
    void mapsFeeNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("FEE", "ST"));
        assertJournalHeader(normal.journal(), "FEE");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "4000", 'C', AMOUNT, "");

        TransactionPostingResult reversal = mapValid(request("FEE", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "4000", 'D', AMOUNT, "");
        assertPosting(reversal.journal().postings().get(1), "2000", 'C', AMOUNT, SRC);
    }

    @Test
    void mapsPixOutNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("PIXOUT", "ST"));
        assertJournalHeader(normal.journal(), "PIXOUT");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "7000", 'C', AMOUNT, DST);

        TransactionPostingResult reversal = mapValid(request("PIXOUT", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "7000", 'D', AMOUNT, DST);
        assertPosting(reversal.journal().postings().get(1), "2000", 'C', AMOUNT, SRC);
    }

    @Test
    void mapsPixInNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("PIXIN", "ST"));
        assertJournalHeader(normal.journal(), "PIXIN");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "7000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "2000", 'C', AMOUNT, DST);

        TransactionPostingResult reversal = mapValid(request("PIXIN", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "2000", 'D', AMOUNT, DST);
        assertPosting(reversal.journal().postings().get(1), "7000", 'C', AMOUNT, SRC);
    }

    @Test
    void mapsCredDisbNormalAndReversal() {
        TransactionPostingResult normal = mapValid(
                request("CREDDISB", "ST", 0L, 8_000L, 0L, 2_000L, 0, List.of()));
        assertJournalHeader(normal.journal(), "CREDDISB");
        assertEquals(4, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "3000", 'D', 8_000L, FACILITY);
        assertPosting(normal.journal().postings().get(1), "2000", 'C', 8_000L, DST);
        assertPosting(normal.journal().postings().get(2), "2000", 'D', 2_000L, DST);
        assertPosting(normal.journal().postings().get(3), "4000", 'C', 2_000L, "");

        TransactionPostingResult reversal = mapValid(
                request("CREDDISB", "RV", 0L, 8_000L, 0L, 2_000L, 0, List.of()));
        assertEquals(4, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "3000", 'C', 8_000L, FACILITY);
        assertPosting(reversal.journal().postings().get(1), "2000", 'D', 8_000L, DST);
        assertPosting(reversal.journal().postings().get(2), "2000", 'C', 2_000L, DST);
        assertPosting(reversal.journal().postings().get(3), "4000", 'D', 2_000L, "");
    }

    @Test
    void mapsCredDisbWithoutFee() {
        TransactionPostingResult result = mapValid(
                request("CREDDISB", "ST", 0L, 8_000L, 0L, 0L, 0, List.of()));
        assertEquals(2, result.journal().postings().size());
        assertPosting(result.journal().postings().get(0), "3000", 'D', 8_000L, FACILITY);
        assertPosting(result.journal().postings().get(1), "2000", 'C', 8_000L, DST);

        TransactionPostingResult negativeFee = mapValid(
                request("CREDDISB", "ST", 0L, 8_000L, 0L, -1L, 0, List.of()));
        assertEquals(2, negativeFee.journal().postings().size());
    }

    @Test
    void mapsCredRepyNormalAndReversal() {
        TransactionPostingResult normal = mapValid(
                request("CREDREPY", "ST", 0L, 7_000L, 2_000L, 1_000L, 0, List.of()));
        assertJournalHeader(normal.journal(), "CREDREPY");
        assertEquals(6, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', 1_000L, SRC);
        assertPosting(normal.journal().postings().get(1), "4000", 'C', 1_000L, "");
        assertPosting(normal.journal().postings().get(2), "2000", 'D', 2_000L, SRC);
        assertPosting(normal.journal().postings().get(3), "4100", 'C', 2_000L, "");
        assertPosting(normal.journal().postings().get(4), "2000", 'D', 7_000L, SRC);
        assertPosting(normal.journal().postings().get(5), "3000", 'C', 7_000L, FACILITY);

        TransactionPostingResult reversal = mapValid(
                request("CREDREPY", "RV", 0L, 7_000L, 2_000L, 1_000L, 0, List.of()));
        assertEquals(6, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "2000", 'C', 1_000L, SRC);
        assertPosting(reversal.journal().postings().get(1), "4000", 'D', 1_000L, "");
        assertPosting(reversal.journal().postings().get(2), "2000", 'C', 2_000L, SRC);
        assertPosting(reversal.journal().postings().get(3), "4100", 'D', 2_000L, "");
        assertPosting(reversal.journal().postings().get(4), "2000", 'C', 7_000L, SRC);
        assertPosting(reversal.journal().postings().get(5), "3000", 'D', 7_000L, FACILITY);
    }

    @Test
    void mapsCredRepyOptionalLegs() {
        TransactionPostingResult feeOnly = mapValid(
                request("CREDREPY", "ST", 0L, 0L, 0L, 1_000L, 0, List.of()));
        assertEquals(2, feeOnly.journal().postings().size());
        assertPosting(feeOnly.journal().postings().get(0), "2000", 'D', 1_000L, SRC);
        assertPosting(feeOnly.journal().postings().get(1), "4000", 'C', 1_000L, "");

        TransactionPostingResult interestOnly = mapValid(
                request("CREDREPY", "ST", 0L, 0L, 2_000L, 0L, 0, List.of()));
        assertEquals(2, interestOnly.journal().postings().size());
        assertPosting(interestOnly.journal().postings().get(0), "2000", 'D', 2_000L, SRC);
        assertPosting(interestOnly.journal().postings().get(1), "4100", 'C', 2_000L, "");

        TransactionPostingResult principalOnly = mapValid(
                request("CREDREPY", "ST", 0L, 3_000L, 0L, 0L, 0, List.of()));
        assertEquals(2, principalOnly.journal().postings().size());
        assertPosting(principalOnly.journal().postings().get(0), "2000", 'D', 3_000L, SRC);
        assertPosting(principalOnly.journal().postings().get(1), "3000", 'C', 3_000L, FACILITY);

        TransactionPostingResult feeAndPrincipal = mapValid(
                request("CREDREPY", "ST", 0L, 3_000L, 0L, 1_000L, 0, List.of()));
        assertEquals(4, feeAndPrincipal.journal().postings().size());
        assertPosting(feeAndPrincipal.journal().postings().get(0), "2000", 'D', 1_000L, SRC);
        assertPosting(feeAndPrincipal.journal().postings().get(1), "4000", 'C', 1_000L, "");
        assertPosting(feeAndPrincipal.journal().postings().get(2), "2000", 'D', 3_000L, SRC);
        assertPosting(feeAndPrincipal.journal().postings().get(3), "3000", 'C', 3_000L, FACILITY);

        TransactionPostingResult negativeComponents = mapValid(
                request("CREDREPY", "ST", 0L, 3_000L, -2_000L, -1_000L, 0, List.of()));
        assertEquals(2, negativeComponents.journal().postings().size());
        assertPosting(negativeComponents.journal().postings().get(0), "2000", 'D', 3_000L, SRC);
        assertPosting(negativeComponents.journal().postings().get(1), "3000", 'C', 3_000L, FACILITY);
    }

    @Test
    void mapsCredRepyWithNoComponentsToEmptyJournal() {
        TransactionPostingResult result = mapAccepted(
                request("CREDREPY", "ST", 0L, 0L, 0L, 0L, 0, List.of()));
        assertTrue(result.journal().postings().isEmpty());

        ValidationResult validation = validator.validate(result.journal(), GL);
        assertFalse(validation.accepted());
        assertEquals("INVALID POSTING COUNT", validation.message());
    }

    @Test
    void mapsCredFeeNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("CREDFEE", "ST"));
        assertJournalHeader(normal.journal(), "CREDFEE");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "4000", 'C', AMOUNT, "");

        TransactionPostingResult reversal = mapValid(request("CREDFEE", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "2000", 'C', AMOUNT, SRC);
        assertPosting(reversal.journal().postings().get(1), "4000", 'D', AMOUNT, "");
    }

    @Test
    void mapsCredWoffNormalAndReversal() {
        TransactionPostingResult normal = mapValid(request("CREDWOFF", "ST"));
        assertJournalHeader(normal.journal(), "CREDWOFF");
        assertEquals(2, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "5100", 'D', AMOUNT, "");
        assertPosting(normal.journal().postings().get(1), "3000", 'C', AMOUNT, FACILITY);

        TransactionPostingResult reversal = mapValid(request("CREDWOFF", "RV"));
        assertEquals(2, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "5100", 'C', AMOUNT, "");
        assertPosting(reversal.journal().postings().get(1), "3000", 'D', AMOUNT, FACILITY);
    }

    @Test
    void mapsCredChrgIgnoresReversal() {
        for (String status : List.of("ST", "RT", "RV")) {
            TransactionPostingResult result = mapValid(request("CREDCHRG", status));
            assertJournalHeader(result.journal(), "CREDCHRG");
            assertEquals(2, result.journal().postings().size());
            assertPosting(result.journal().postings().get(0), "3000", 'D', AMOUNT, FACILITY);
            assertPosting(result.journal().postings().get(1), "2000", 'C', AMOUNT, "");
        }
    }

    @Test
    void mapsCredRefIgnoresReversal() {
        for (String status : List.of("ST", "RT", "RV")) {
            TransactionPostingResult result = mapValid(request("CREDREF", status));
            assertJournalHeader(result.journal(), "CREDREF");
            assertEquals(2, result.journal().postings().size());
            assertPosting(result.journal().postings().get(0), "2000", 'D', AMOUNT, "");
            assertPosting(result.journal().postings().get(1), "3000", 'C', AMOUNT, FACILITY);
        }
    }

    @Test
    void mapsSplitPixNormalAndReversal() {
        List<SplitLeg> legs = List.of(
                new SplitLeg("PARTICIPANT", "P1", 6_000L),
                new SplitLeg("CUSTOMER", "P2", 4_000L));

        TransactionPostingResult normal = mapValid(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 2, legs));
        assertJournalHeader(normal.journal(), "SPLITPIX");
        assertEquals(3, normal.journal().postings().size());
        assertPosting(normal.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(normal.journal().postings().get(1), "7000", 'C', 6_000L, "P1");
        assertPosting(normal.journal().postings().get(2), "2000", 'C', 4_000L, "P2");

        TransactionPostingResult reversal = mapValid(
                request("SPLITPIX", "RV", AMOUNT, 0L, 0L, 0L, 2, legs));
        assertEquals(3, reversal.journal().postings().size());
        assertPosting(reversal.journal().postings().get(0), "2000", 'C', AMOUNT, SRC);
        assertPosting(reversal.journal().postings().get(1), "7000", 'D', 6_000L, "P1");
        assertPosting(reversal.journal().postings().get(2), "2000", 'D', 4_000L, "P2");
    }

    @Test
    void mapsSplitPixWithOneLeg() {
        TransactionPostingResult result = mapValid(request(
                "SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                List.of(new SplitLeg("CUSTOMER", "P1", AMOUNT))));
        assertEquals(2, result.journal().postings().size());
        assertPosting(result.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(result.journal().postings().get(1), "2000", 'C', AMOUNT, "P1");
    }

    @Test
    void mapsSplitPixWithTwentyLegs() {
        List<SplitLeg> legs = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            legs.add(new SplitLeg(
                    i % 2 == 0 ? "PARTICIPANT" : "CUSTOMER", "P" + i, 500L));
        }

        TransactionPostingResult result = mapValid(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 20, legs));
        assertEquals(21, result.journal().postings().size());
        assertPosting(result.journal().postings().get(0), "2000", 'D', AMOUNT, SRC);
        assertPosting(result.journal().postings().get(1), "7000", 'C', 500L, "P0");
        assertPosting(result.journal().postings().get(20), "2000", 'C', 500L, "P19");
    }

    @Test
    void mapsSplitPixIgnoresLegsBeyondSplitCount() {
        List<SplitLeg> legs = List.of(
                new SplitLeg("PARTICIPANT", "P1", AMOUNT),
                new SplitLeg("CUSTOMER", "", 0L));

        TransactionPostingResult result = mapValid(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1, legs));
        assertEquals(2, result.journal().postings().size());
        assertPosting(result.journal().postings().get(1), "7000", 'C', AMOUNT, "P1");
    }

    @Test
    void treatsPaddedParticipantRoleAsParticipant() {
        TransactionPostingResult result = mapValid(request(
                "SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                List.of(new SplitLeg("PARTICIPANT ", "P1", AMOUNT))));
        assertPosting(result.journal().postings().get(1), "7000", 'C', AMOUNT, "P1");
    }

    @Test
    void rejectsSplitPixInvalidLegCount() {
        List<SplitLeg> legs = List.of(new SplitLeg("CUSTOMER", "P1", AMOUNT));

        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 0, List.of()),
                "INVALID SPLIT LEG COUNT");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 21, legs),
                "INVALID SPLIT LEG COUNT");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, -1, legs),
                "INVALID SPLIT LEG COUNT");
    }

    @Test
    void rejectsSplitPixInvalidLeg() {
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", "P1", 0L))),
                "INVALID SPLIT LEG");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", "P1", -1L))),
                "INVALID SPLIT LEG");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", "", AMOUNT))),
                "INVALID SPLIT LEG");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", "   ", AMOUNT))),
                "INVALID SPLIT LEG");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", null, AMOUNT))),
                "INVALID SPLIT LEG");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 2,
                        List.of(new SplitLeg("CUSTOMER", "P1", AMOUNT))),
                "INVALID SPLIT LEG");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 2,
                        Arrays.asList(new SplitLeg("CUSTOMER", "P1", AMOUNT), null)),
                "INVALID SPLIT LEG");
    }

    @Test
    void rejectsSplitPixUnbalanced() {
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", "P1", AMOUNT - 1L))),
                "SPLIT POST NOT BALANCED");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 1,
                        List.of(new SplitLeg("CUSTOMER", "P1", AMOUNT + 1L))),
                "SPLIT POST NOT BALANCED");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 2,
                        List.of(
                                new SplitLeg("PARTICIPANT", "P1", 6_000L),
                                new SplitLeg("CUSTOMER", "P2", 3_000L))),
                "SPLIT POST NOT BALANCED");
    }

    @Test
    void splitPixChecksCountBeforeLegsAndLegsBeforeSum() {
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 0,
                        List.of(new SplitLeg("CUSTOMER", "", 0L))),
                "INVALID SPLIT LEG COUNT");
        assertRejected(
                request("SPLITPIX", "ST", AMOUNT, 0L, 0L, 0L, 2,
                        List.of(
                                new SplitLeg("CUSTOMER", "P1", 0L),
                                new SplitLeg("CUSTOMER", "P2", 1L))),
                "INVALID SPLIT LEG");
    }

    @Test
    void rejectsUnknownType() {
        assertRejected(request("BOGUS", "ST"), "UNKNOWN TXN TYPE");
        assertRejected(request(null, "ST"), "UNKNOWN TXN TYPE");
        assertRejected(request("", "ST"), "UNKNOWN TXN TYPE");
        assertRejected(request("deposit", "ST"), "UNKNOWN TXN TYPE");
        assertRejected(request("DEPOSITX", "ST"), "UNKNOWN TXN TYPE");
    }

    @Test
    void acceptsTrailingSpacePaddedType() {
        TransactionPostingResult result = mapValid(request("DEPOSIT ", "ST"));
        assertEquals(2, result.journal().postings().size());
        assertPosting(result.journal().postings().get(0), "1000", 'D', AMOUNT, "");
        assertPosting(result.journal().postings().get(1), "2000", 'C', AMOUNT, DST);
    }

    @Test
    void reversesForReturnAndReversalStatusesOnly() {
        for (String status : List.of("RT", "RV")) {
            TransactionPostingResult result = mapValid(request("DEPOSIT", status));
            assertPosting(result.journal().postings().get(0), "2000", 'D', AMOUNT, DST);
            assertPosting(result.journal().postings().get(1), "1000", 'C', AMOUNT, "");
        }
        for (String status : Arrays.asList("ST", "CP", null, "rt")) {
            TransactionPostingResult result = mapValid(request("DEPOSIT", status));
            assertPosting(result.journal().postings().get(0), "1000", 'D', AMOUNT, "");
            assertPosting(result.journal().postings().get(1), "2000", 'C', AMOUNT, DST);
        }
    }

    @Test
    void copiesJournalHeaderAndCommonPostingFields() {
        TransactionPostingRequest request = new TransactionPostingRequest(
                "TXN-42",
                "DEPOSIT",
                "ST",
                "SRC-1",
                "DST-1",
                12_345L,
                "USD",
                "custom description",
                "OP-9",
                "CORR-9",
                "REQ-9",
                "reason",
                "origin",
                "20261231",
                "JRN-42",
                "REF-9",
                "FAC-9",
                0L,
                0L,
                0L,
                0,
                List.of(),
                "20270101",
                3);

        TransactionPostingResult result = mapValid(request);
        Journal journal = result.journal();
        assertEquals("JRN-42", journal.journalId());
        assertEquals("TXN-42", journal.txnId());
        assertEquals("DEPOSIT", journal.type());
        assertEquals("20261231", journal.bizDate());
        assertEquals("TXN", journal.channel());
        assertEquals("OP-9", journal.operator());
        assertEquals("CORR-9", journal.corr());
        assertEquals("REQ-9", journal.request());
        assertEquals(2, journal.postings().size());
        for (Posting posting : journal.postings()) {
            assertEquals("USD", posting.currency());
            assertEquals("custom description", posting.description());
            assertEquals("20261231", posting.valueDate());
        }
    }

    @Test
    void rejectsNullRequest() {
        TransactionPostingResult result = mapper.map(null);
        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("TRANSACTION REQUEST REQUIRED", result.message());
        assertNull(result.journal());
    }

    @Test
    void leavesPostingValidationToPostingValidator() {
        TransactionPostingResult result = mapAccepted(
                request("CREDFEE", "ST", 0L, 0L, 0L, 0L, 0, List.of()));
        assertEquals(2, result.journal().postings().size());

        ValidationResult validation = validator.validate(result.journal(), GL);
        assertFalse(validation.accepted());
        assertEquals("AMOUNT MUST BE POSITIVE", validation.message());
    }

    private TransactionPostingResult mapAccepted(TransactionPostingRequest request) {
        TransactionPostingResult result = mapper.map(request);
        assertTrue(result.accepted());
        assertEquals("00", result.rc());
        assertEquals("", result.message());
        assertNotNull(result.journal());
        return result;
    }

    private TransactionPostingResult mapValid(TransactionPostingRequest request) {
        TransactionPostingResult result = mapAccepted(request);
        ValidationResult validation = validator.validate(result.journal(), GL);
        assertTrue(validation.accepted(), validation.message());
        return result;
    }

    private void assertRejected(TransactionPostingRequest request, String message) {
        TransactionPostingResult result = mapper.map(request);
        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals(message, result.message());
        assertNull(result.journal());
    }

    private static void assertJournalHeader(Journal journal, String type) {
        assertEquals(JRN_ID, journal.journalId());
        assertEquals(TXN_ID, journal.txnId());
        assertEquals(type, journal.type());
        assertEquals(BIZ_DATE, journal.bizDate());
        assertEquals("TXN", journal.channel());
        assertEquals(OPERATOR, journal.operator());
        assertEquals(CORR, journal.corr());
        assertEquals(REQUEST, journal.request());
    }

    private static void assertPosting(
            Posting posting, String glCode, char dc, long amountPaise, String entity) {
        assertEquals(glCode, posting.glCode());
        assertEquals(dc, posting.dc());
        assertEquals(amountPaise, posting.amountPaise());
        assertEquals(entity, posting.entity());
        assertEquals(CURRENCY, posting.currency());
        assertEquals(DESCR, posting.description());
        assertEquals(BIZ_DATE, posting.valueDate());
    }

    private static TransactionPostingRequest request(String type, String status) {
        return request(type, status, AMOUNT, 0L, 0L, 0L, 0, List.of());
    }

    private static TransactionPostingRequest request(
            String type,
            String status,
            long amountPaise,
            long principalPaise,
            long interestPaise,
            long feePaise,
            int splitCount,
            List<SplitLeg> splitLegs) {
        return new TransactionPostingRequest(
                TXN_ID,
                type,
                status,
                SRC,
                DST,
                amountPaise,
                CURRENCY,
                DESCR,
                OPERATOR,
                CORR,
                REQUEST,
                "",
                "",
                BIZ_DATE,
                JRN_ID,
                "",
                FACILITY,
                principalPaise,
                interestPaise,
                feePaise,
                splitCount,
                splitLegs,
                "",
                0);
    }
}
