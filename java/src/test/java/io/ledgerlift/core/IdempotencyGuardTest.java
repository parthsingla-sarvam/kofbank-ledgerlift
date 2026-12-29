package io.ledgerlift.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class IdempotencyGuardTest {

    private static final String REQ_ID = "REQ-0001";

    private final InMemoryIdempotencyStore store = new InMemoryIdempotencyStore();
    private final List<AuditRecord> audits = new ArrayList<>();
    private final List<EventRecord> events = new ArrayList<>();
    private final IdempotencyGuard guard = new IdempotencyGuard(store, audits::add, events::add);

    @Test
    void firstRequestExecutesAndMarksComplete() {
        IdempotencyRequest req = request("POST", "T00000000001", REQ_ID, 10000L);
        AtomicInteger calls = new AtomicInteger();
        TransactionResult result = guard.execute(req, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 10000L);
        });

        assertEquals("00", result.rc());
        assertEquals(1, calls.get());
        IdempotencyRecord record = store.get(REQ_ID);
        assertNotNull(record);
        assertTrue(record.isCompleted());
        assertEquals(result, record.result());
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
    }

    @Test
    void replayReturnsStoredResultWithoutReexecuting() {
        IdempotencyRequest req = request("POST", "T00000000001", REQ_ID, 10000L);
        AtomicInteger calls = new AtomicInteger();
        TransactionResult first = guard.execute(req, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 10000L);
        });
        TransactionResult second = guard.execute(req, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 99999L);
        });

        assertEquals(first, second);
        assertEquals(1, calls.get());
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
    }

    @Test
    void payloadMismatchIsRejected() {
        IdempotencyRequest firstReq = request("POST", "T00000000001", REQ_ID, 10000L);
        guard.execute(firstReq, r -> success("T00000000001", "PO", 10000L));

        IdempotencyRequest mismatch = request("POST", "T00000000001", REQ_ID, 20000L);
        AtomicInteger calls = new AtomicInteger();
        TransactionResult result = guard.execute(mismatch, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 20000L);
        });

        assertEquals("26", result.rc());
        assertEquals("IDEMPOTENT REQUEST PAYLOAD MISMATCH", result.message());
        assertEquals(0, calls.get());
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
    }

    @Test
    void failedRequestIsRecordedAndRetryReexecutes() {
        IdempotencyRequest req = request("POST", "T00000000001", REQ_ID, 10000L);
        AtomicInteger calls = new AtomicInteger();
        TransactionResult failed = guard.execute(req, r -> {
            calls.incrementAndGet();
            return TransactionResult.error("20", "INSUFFICIENT FUNDS");
        });

        assertEquals("20", failed.rc());
        assertEquals(1, calls.get());
        IdempotencyRecord record = store.get(REQ_ID);
        assertNotNull(record);
        assertTrue(record.isFailed());
        assertEquals("INSUFFICIENT FUNDS", record.failureMessage());
        assertEquals(0, audits.size());
        assertEquals(0, events.size());

        TransactionResult retried = guard.execute(req, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 10000L);
        });

        assertEquals("00", retried.rc());
        assertEquals(2, calls.get());
        assertTrue(store.get(REQ_ID).isCompleted());
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
    }

    @Test
    void inProgressRequestReturns24() {
        IdempotencyRequest req = request("POST", "T00000000001", REQ_ID, 10000L);
        store.begin(REQ_ID, "TXN.POST", IdempotencyGuard.computeFingerprint(req));

        AtomicInteger calls = new AtomicInteger();
        TransactionResult result = guard.execute(req, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 10000L);
        });

        assertEquals("24", result.rc());
        assertEquals("REQUEST IN PROGRESS", result.message());
        assertEquals(0, calls.get());
    }

    @Test
    void blankRequestSkipsIdempotency() {
        IdempotencyRequest req = request("POST", "T00000000001", "   ", 10000L);
        AtomicInteger calls = new AtomicInteger();
        TransactionResult result = guard.execute(req, r -> {
            calls.incrementAndGet();
            return success("T00000000001", "PO", 10000L);
        });

        assertEquals("00", result.rc());
        assertEquals(1, calls.get());
        assertNull(store.get("   "));
        assertEquals(1, audits.size());
        assertEquals(1, events.size());
    }

    @Test
    void createRequestLockRejectsConcurrentDuplicate() throws Exception {
        IdempotencyRequest req = request("CREATE", "T00000000001", REQ_ID, 10000L);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<TransactionResult> first = pool.submit(() -> guard.execute(req, r -> {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return success("T00000000001", "VA", 10000L);
            }));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            TransactionResult second = guard.execute(req, r -> success("T00000000001", "VA", 10000L));
            assertEquals("24", second.rc());
            assertEquals("REQUEST IN PROGRESS", second.message());

            release.countDown();
            assertEquals("00", first.get(5, TimeUnit.SECONDS).rc());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void txnLockRejectsConcurrentPost() throws Exception {
        IdempotencyRequest firstReq = request("POST", "T00000000001", "REQ-A", 10000L);
        IdempotencyRequest secondReq = request("POST", "T00000000001", "REQ-B", 10000L);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<TransactionResult> first = pool.submit(() -> guard.execute(firstReq, r -> {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return success("T00000000001", "PO", 10000L);
            }));
            assertTrue(entered.await(5, TimeUnit.SECONDS));

            TransactionResult second = guard.execute(secondReq, r -> success("T00000000001", "PO", 10000L));
            assertEquals("24", second.rc());
            assertEquals("TXN LOCK HELD", second.message());

            release.countDown();
            assertEquals("00", first.get(5, TimeUnit.SECONDS).rc());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void auditIncludesOperatorAndEventTypeMapsStatus() {
        IdempotencyRequest req = request("POST", "T00000000001", "REQ-RV", 10000L);
        guard.execute(req, r -> success("T00000000001", "RV", 10000L));

        assertEquals(1, audits.size());
        AuditRecord audit = audits.get(0);
        assertEquals("OP01", audit.operator());
        assertEquals("TXN.POST", audit.action());
        assertEquals("T00000000001", audit.entity());
        assertEquals("CORR1", audit.corr());
        assertEquals("RV", audit.before());
        assertEquals("POSTED", audit.after());
        assertEquals("00", audit.result());

        assertEquals(1, events.size());
        EventRecord event = events.get(0);
        assertEquals("TRANSACTION.REVERSED.v1", event.type());
        assertEquals("T00000000001", event.key());
        assertEquals("T00000000001|RV|100.00|BRL", event.payload());
    }

    @Test
    void fingerprintIsDeterministicAndSensitiveToPayload() {
        IdempotencyRequest a = request("POST", "T00000000001", REQ_ID, 10000L);
        IdempotencyRequest b = request("POST", "T00000000001", REQ_ID, 10000L);
        IdempotencyRequest c = request("POST", "T00000000001", REQ_ID, 10001L);

        assertEquals(IdempotencyGuard.computeFingerprint(a), IdempotencyGuard.computeFingerprint(b));
        assertNotEquals(IdempotencyGuard.computeFingerprint(a), IdempotencyGuard.computeFingerprint(c));
    }

    private static IdempotencyRequest request(
            String op, String txnId, String requestId, long amountPaise) {
        return new IdempotencyRequest(
                op,
                txnId,
                "DEPOSIT",
                "A00000000001",
                "A00000000002",
                amountPaise,
                "BRL",
                "TEST",
                "OP01",
                "CORR1",
                requestId);
    }

    private static TransactionResult success(String id, String status, long amountPaise) {
        return new TransactionResult(
                id,
                status,
                "DEPOSIT",
                amountPaise,
                "J00000000001",
                "00",
                "POSTED");
    }
}
