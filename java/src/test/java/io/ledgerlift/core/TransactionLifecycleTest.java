package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.ledgerlift.core.TransactionLifecycle.TransitionResult;
import org.junit.jupiter.api.Test;

class TransactionLifecycleTest {

    private static void assertTransition(String current, String action, String expectedNext) {
        TransitionResult result = TransactionLifecycle.apply(current, action);
        assertTrue(result.accepted(), current + " + " + action + " should be allowed");
        assertEquals("00", result.rc());
        assertEquals(expectedNext, result.nextState());
        assertEquals("", result.message());
        assertTrue(TransactionLifecycle.isAllowedTransition(current, action));
    }

    private static void assertRejected(String current, String action) {
        TransitionResult result = TransactionLifecycle.apply(current, action);
        assertFalse(result.accepted(), current + " + " + action + " must be rejected");
        assertEquals("20", result.rc());
        assertEquals("", result.nextState());
        assertEquals("INVALID STATE TRANSITION", result.message());
        assertFalse(TransactionLifecycle.isAllowedTransition(current, action));
    }

    @Test
    void happyPathTransitionsMatchBtxnstt() {
        assertTransition("CR", "VALIDATE", "VA");
        assertTransition("VA", "AUTH", "AU");
        assertTransition("AU", "POST", "PO");
        assertTransition("PO", "SETTLE", "ST");
        assertTransition("ST", "COMPLETE", "CP");
    }

    @Test
    void failTransitionsAreAllowedOnlyBeforeSettlement() {
        assertTransition("CR", "FAIL", "RJ");
        assertTransition("VA", "FAIL", "RJ");
        assertTransition("AU", "FAIL", "RJ");
        assertTransition("PO", "FAIL", "RJ");
        assertRejected("ST", "FAIL");
        assertRejected("CP", "FAIL");
        assertRejected("RJ", "FAIL");
    }

    @Test
    void returnAndReverseAreAllowedOnlyFromSettledOrCompleted() {
        assertTransition("ST", "RETURN", "RT");
        assertTransition("CP", "RETURN", "RT");
        assertTransition("ST", "REVERSE", "RV");
        assertTransition("CP", "REVERSE", "RV");
        assertRejected("CR", "RETURN");
        assertRejected("PO", "REVERSE");
        assertRejected("RT", "RETURN");
        assertRejected("RV", "REVERSE");
    }

    @Test
    void cancelIsAllowedOnlyBeforePosting() {
        assertTransition("CR", "CANCEL", "CN");
        assertTransition("VA", "CANCEL", "CN");
        assertTransition("AU", "CANCEL", "CN");
        assertRejected("PO", "CANCEL");
        assertRejected("ST", "CANCEL");
        assertRejected("CP", "CANCEL");
        assertRejected("CN", "CANCEL");
    }

    @Test
    void invalidTransitionsAreRejectedAndNeverProduceNextState() {
        assertRejected("CP", "POST");
        assertRejected("RJ", "CANCEL");
        assertRejected("CR", "AUTH");
        assertRejected("CR", "POST");
        assertRejected("VA", "VALIDATE");
        assertRejected("ST", "SETTLE");
        assertRejected("PO", "COMPLETE");
        assertRejected("UNKNOWN", "POST");
        assertRejected("", "VALIDATE");
        assertRejected(null, "POST");
    }

    @Test
    void unknownActionIsRejectedWithUnknownActionMessage() {
        TransitionResult result = TransactionLifecycle.apply("CR", "EXPLODE");

        assertFalse(result.accepted());
        assertEquals("20", result.rc());
        assertEquals("", result.nextState());
        assertEquals("UNKNOWN ACTION", result.message());
        assertFalse(TransactionLifecycle.isAllowedTransition("CR", "EXPLODE"));
    }
}
